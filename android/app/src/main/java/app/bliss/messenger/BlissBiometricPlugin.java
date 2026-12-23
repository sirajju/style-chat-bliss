package app.bliss.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;

/** Local app-lock convenience only; not login, E2EE key access or device attestation. */
@CapacitorPlugin(name = "BlissBiometric")
public class BlissBiometricPlugin extends Plugin {
    private static final String PREFIX = "bliss_local_biometric_v1_";
    private static final int STRONG = BiometricManager.Authenticators.BIOMETRIC_STRONG;
    // Prompt and active operation are confined to the Activity's main thread.
    private Attempt active;

    private static final class Attempt {
        final String request, alias;
        final PluginCall call;
        final boolean enrollment;
        BiometricPrompt prompt;
        Attempt(String request, String alias, PluginCall call, boolean enrollment) {
            this.request = request; this.alias = alias; this.call = call; this.enrollment = enrollment;
        }
    }
    private SharedPreferences prefs() { return getContext().getSharedPreferences("bliss_local_biometric_v1", Context.MODE_PRIVATE); }
    private String alias(PluginCall call) {
        String scope = call.getString("scope", "");
        return scope.matches("[a-f0-9]{64}") ? PREFIX + scope : null;
    }
    private KeyStore keys() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null); return store;
    }
    private boolean enrolled(String alias) {
        try { return prefs().getBoolean(alias, false) && keys().containsAlias(alias); }
        catch (Exception ignored) { return false; }
    }
    private boolean forget(String alias) {
        boolean marker = prefs().edit().remove(alias).commit();
        try { KeyStore store = keys(); if (store.containsAlias(alias)) store.deleteEntry(alias); return marker; }
        catch (Exception ignored) { return false; }
    }
    private int availability() { try { return BiometricManager.from(getContext()).canAuthenticate(STRONG); } catch (RuntimeException ignored) { return -1; } }
    private String reason(int result) {
        if (result == BiometricManager.BIOMETRIC_SUCCESS) return "";
        if (result == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) return "Enroll a strong biometric in Android settings first.";
        if (result == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE) return "This device has no supported strong biometric sensor.";
        return "Strong biometrics are currently unavailable. Use your Bliss PIN.";
    }

    @PluginMethod
    public void status(PluginCall call) {
        String alias = alias(call);
        if (alias == null) { call.reject("Invalid app-lock scope."); return; }
        int result = availability();
        JSObject out = new JSObject();
        out.put("available", result == BiometricManager.BIOMETRIC_SUCCESS);
        out.put("enabled", enrolled(alias));
        out.put("reason", reason(result));
        call.resolve(out);
    }

    private void generate(String alias) throws Exception {
        if (!forget(alias)) throw new IllegalStateException();
        KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
        KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true);
        if (Build.VERSION.SDK_INT >= 30) builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        else builder.setUserAuthenticationValidityDurationSeconds(-1);
        if (Build.VERSION.SDK_INT >= 24) builder.setInvalidatedByBiometricEnrollment(true);
        generator.initialize(builder.build()); generator.generateKeyPair();
    }

    @PluginMethod
    public void enroll(PluginCall call) { start(call, true); }
    @PluginMethod
    public void unlock(PluginCall call) { start(call, false); }

    private void start(PluginCall call, boolean enrollment) {
        String alias = alias(call);
        String request = call.getString("request", "");
        if (alias == null || !request.matches("[a-f0-9-]{36}")) { call.reject("Invalid biometric request."); return; }
        getActivity().runOnUiThread(() -> {
            if (active != null) { call.reject("Another biometric request is active."); return; }
            int result = availability();
            if (result != BiometricManager.BIOMETRIC_SUCCESS) { call.reject(reason(result)); return; }
            if (!enrollment && !enrolled(alias)) { call.reject("Use your PIN and enable biometrics in Settings."); return; }
            if (enrollment && enrolled(alias)) { call.reject("Biometrics are already enabled."); return; }
            Attempt attempt = new Attempt(request, alias, call, enrollment);
            active = attempt;
            try {
                if (enrollment) generate(alias);
                KeyStore store = keys();
                PrivateKey key = (PrivateKey)store.getKey(alias, null);
                if (key == null) throw new IllegalStateException();
                Signature signature = Signature.getInstance("SHA256withECDSA");
                signature.initSign(key);
                byte[] challenge = new byte[32];
                new SecureRandom().nextBytes(challenge);
                attempt.prompt = new BiometricPrompt(getActivity(), ContextCompat.getMainExecutor(getContext()), new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult authentication) {
                        if (active != attempt) return;
                        try {
                            BiometricPrompt.CryptoObject crypto = authentication.getCryptoObject();
                            Signature authorized = crypto == null ? null : crypto.getSignature();
                            if (authorized == null) throw new IllegalStateException();
                            authorized.update(challenge);
                            byte[] proof = authorized.sign();
                            Signature verify = Signature.getInstance("SHA256withECDSA");
                            verify.initVerify(store.getCertificate(alias)); verify.update(challenge);
                            if (!verify.verify(proof)) throw new IllegalStateException();
                            if (enrollment && !prefs().edit().putBoolean(alias, true).commit()) throw new IllegalStateException();
                            finish(attempt, true, "");
                        } catch (Exception failure) { finish(attempt, false, "Biometric verification could not be completed. Use your Bliss PIN."); }
                    }
                    @Override
                    public void onAuthenticationError(int code, CharSequence message) {
                        if (active != attempt) return;
                        finish(attempt, false, "Biometric authentication did not complete. Use your Bliss PIN.");
                    }
                    // A non-matching scan leaves Android's prompt in control of retries.
                    @Override public void onAuthenticationFailed() {}
                });
                BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(enrollment ? "Enable Bliss biometric unlock" : "Unlock Bliss")
                    .setSubtitle("Confirm with an enrolled strong biometric")
                    .setAllowedAuthenticators(STRONG)
                    .setNegativeButtonText("Use Bliss PIN")
                    .build();
                attempt.prompt.authenticate(info, new BiometricPrompt.CryptoObject(signature));
            } catch (KeyPermanentlyInvalidatedException changed) {
                forget(alias);
                finish(attempt, false, "Android biometric enrollment changed. Use your PIN and enable biometrics again.");
            } catch (Exception failure) {
                finish(attempt, false, "Could not use the biometric key. Use your Bliss PIN.");
            }
        });
    }

    private void finish(Attempt attempt, boolean authenticated, String message) {
        if (active != attempt) return;
        active = null;
        if (attempt.enrollment && !authenticated) forget(attempt.alias);
        JSObject out = new JSObject();
        out.put("authenticated", authenticated);
        out.put("reason", message);
        attempt.call.resolve(out);
    }

    private void cancelActive() {
        Attempt attempt = active;
        if (attempt == null) return;
        finish(attempt, false, "Biometric authentication cancelled.");
        if (attempt.prompt != null) attempt.prompt.cancelAuthentication();
    }
    @PluginMethod
    public void cancel(PluginCall call) {
        String request = call.getString("request", "");
        getActivity().runOnUiThread(() -> {
            if (active != null && active.request.equals(request)) cancelActive();
            call.resolve();
        });
    }
    @PluginMethod
    public void remove(PluginCall call) {
        String alias = alias(call);
        if (alias == null) { call.reject("Invalid app-lock scope."); return; }
        getActivity().runOnUiThread(() -> {
            if (active != null && active.alias.equals(alias)) cancelActive();
            if (forget(alias)) call.resolve(); else call.reject("Could not remove the biometric key.");
        });
    }
    @Override protected void handleOnDestroy() {
        cancelActive();
        super.handleOnDestroy();
    }
}
