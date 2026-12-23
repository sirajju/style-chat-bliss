package app.bliss.messenger;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.view.WindowManager;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;

/**
 * Native Capacitor bridge for Bliss Android security capabilities (A1/A2/A3).
 */
@CapacitorPlugin(name = "BlissSecurity")
public class BlissSecurityPlugin extends Plugin {
    private static final String KEY_ALIAS = "bliss_device_attest_key_v1";
    private static final int MAX_EVIDENCE_CERTS = 8;
    private static final int MAX_EVIDENCE_CERT_BYTES = 16 * 1024;
    private static final int MAX_EVIDENCE_DER_BYTES = 40 * 1024;

    @PluginMethod
    public void setSecureWindow(PluginCall call) {
        Boolean enabled = call.getBoolean("enabled", true);
        getActivity().runOnUiThread(() -> {
            if (Boolean.TRUE.equals(enabled)) {
                getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            } else {
                getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            JSObject out = new JSObject();
            out.put("enabled", Boolean.TRUE.equals(enabled));
            call.resolve(out);
        });
    }

    @PluginMethod
    public void openSecureViewOnce(PluginCall call) {
        String b64 = call.getString("base64");
        if (b64 == null || b64.isEmpty()) {
            call.reject("Missing media bytes.");
            return;
        }
        try {
            byte[] raw = Base64.decode(b64, Base64.DEFAULT);
            if (raw.length == 0 || raw.length > 25 * 1024 * 1024) {
                call.reject("Invalid media size.");
                return;
            }
            SecureViewOnceActivity.stageBytes(raw);
            Intent intent = new Intent(getContext(), SecureViewOnceActivity.class);
            getActivity().startActivity(intent);
            JSObject out = new JSObject();
            out.put("opened", true);
            call.resolve(out);
        } catch (Exception e) {
            SecureViewOnceActivity.clearStaged();
            call.reject("Could not open protected viewer.");
        }
    }

    @PluginMethod
    public void generateAttestedKey(PluginCall call) {
        String challengeHex = call.getString("challenge");
        if (challengeHex == null || challengeHex.length() < 32) {
            call.reject("Server challenge required.");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            call.reject("Key attestation requires Android 7.0 or newer.");
            return;
        }
        try {
            byte[] challenge = hexToBytes(challengeHex);
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS);
            }
            KeyPairGenerator kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                "AndroidKeyStore"
            );
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(challenge)
                .build();
            kpg.initialize(spec);
            kpg.generateKeyPair();

            Certificate[] chain = ks.getCertificateChain(KEY_ALIAS);
            JSArray certs = new JSArray();
            if (chain != null) {
                for (Certificate c : chain) {
                    certs.put(Base64.encodeToString(c.getEncoded(), Base64.NO_WRAP));
                }
            }
            JSObject out = new JSObject();
            out.put("certificateChain", certs);
            call.resolve(out);
        } catch (Exception e) {
            call.reject("Could not generate attested device key: " + e.getMessage());
        }
    }

    // Each enrollment gets a separate alias. Never rotate or overwrite another
    // account's key. Possession of this key is not proof of secure hardware.
    @PluginMethod
    public synchronized void createDeviceProof(PluginCall call) {
        String id = call.getString("challengeId");
        String challenge = call.getString("challenge");
        if (id == null || !id.matches("ac_[0-9a-f]{20}") ||
                challenge == null || !challenge.matches("[0-9a-f]{64}")) {
            call.reject("Invalid enrollment challenge.");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            call.reject("Device key enrollment requires Android 7.0 or newer.");
            return;
        }
        boolean includeEvidence = Boolean.TRUE.equals(call.getBoolean("includeCertificateEvidence", false));
        String alias = "bliss_device_enroll_v2_" + id.substring(3);
        KeyStore ks = null;
        boolean created = false;
        try {
            ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(alias)) {
                call.reject("Enrollment challenge already used on this phone.");
                return;
            }
            KeyPairGenerator generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(hexToBytes(challenge))
                .build());
            created = true;
            generator.generateKeyPair();
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign((PrivateKey) ks.getKey(alias, null));
            signature.update(("bliss.android.enroll.v1:" + id + ":" + challenge)
                .getBytes(StandardCharsets.UTF_8));
            JSObject out = new JSObject();
            out.put("publicKey", Base64.encodeToString(
                ks.getCertificate(alias).getPublicKey().getEncoded(), Base64.NO_WRAP));
            out.put("signature", Base64.encodeToString(signature.sign(), Base64.NO_WRAP));
            if (includeEvidence) {
                // Only the enrollment alias generated for this specific
                // challenge, never a global or unrelated Android key.
                Certificate[] chain = ks.getCertificateChain(alias);
                if (chain == null || chain.length < 2 || chain.length > MAX_EVIDENCE_CERTS) {
                    throw new IllegalStateException("Certificate evidence unavailable");
                }
                JSArray evidence = new JSArray();
                int total = 0;
                for (Certificate cert : chain) {
                    byte[] der = cert.getEncoded();
                    if (der.length == 0 || der.length > MAX_EVIDENCE_CERT_BYTES) {
                        throw new IllegalStateException("Certificate evidence too large");
                    }
                    total += der.length;
                    if (total > MAX_EVIDENCE_DER_BYTES) {
                        throw new IllegalStateException("Certificate evidence too large");
                    }
                    evidence.put(Base64.encodeToString(der, Base64.NO_WRAP));
                }
                out.put("certificateChain", evidence);
            }
            call.resolve(out);
        } catch (Exception e) {
            if (created && ks != null) {
                try { ks.deleteEntry(alias); } catch (Exception ignored) {}
            }
            call.reject("Device key enrollment unavailable on this phone.");
        }
    }

    // Only sign the typed session proof using an existing enrollment alias.
    // No arbitrary payload, key generation, export, or trust elevation.
    @PluginMethod
    public synchronized void signSessionProof(PluginCall call) {
        String deviceId = call.getString("deviceId");
        String challengeId = call.getString("challengeId");
        String challenge = call.getString("challenge");
        if (deviceId == null || !deviceId.matches("ad_[0-9a-f]{20}") ||
                challengeId == null || !challengeId.matches("ap_[0-9a-f]{20}") ||
                challenge == null || !challenge.matches("[0-9a-f]{64}")) {
            call.reject("Invalid session proof challenge.");
            return;
        }
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            String alias = "bliss_device_enroll_v2_" + deviceId.substring(3);
            java.security.Key key = ks.getKey(alias, null);
            if (!(key instanceof PrivateKey)) {
                call.reject("Enrollment key is not available on this phone.");
                return;
            }
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign((PrivateKey) key);
            signature.update(("bliss.android.session-proof.v1:" + deviceId + ":" + challengeId + ":" + challenge)
                .getBytes(StandardCharsets.UTF_8));
            JSObject out = new JSObject();
            out.put("signature", Base64.encodeToString(signature.sign(), Base64.NO_WRAP));
            call.resolve(out);
        } catch (Exception e) {
            call.reject("Could not sign the session proof on this phone.");
        }
    }

    // Pairing diagnostic: only sign a fixed typed transcript and require
    // the challenge's Android fingerprint to match this local enrollment.
    @PluginMethod
    public synchronized void signPairingProof(PluginCall call) {
        String deviceId = call.getString("deviceId");
        String e2eeId = call.getString("e2eeId");
        String id = call.getString("id");
        String origin = call.getString("origin");
        String challenge = call.getString("challenge");
        String androidHash = call.getString("androidHash");
        String e2eeHash = call.getString("e2eeHash");
        if (deviceId == null || !deviceId.matches("ad_[0-9a-f]{20}") ||
                e2eeId == null || !e2eeId.matches("[0-9a-f]{24}") ||
                id == null || !id.matches("ab_[0-9a-f]{20}") ||
                origin == null || !origin.matches("https://[a-z0-9.\\[\\]:-]{1,255}") ||
                challenge == null || !challenge.matches("[0-9a-f]{64}") ||
                androidHash == null || !androidHash.matches("[0-9a-f]{64}") ||
                e2eeHash == null || !e2eeHash.matches("[0-9a-f]{64}")) {
            call.reject("Invalid key-pairing challenge.");
            return;
        }
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            String alias = "bliss_device_enroll_v2_" + deviceId.substring(3);
            java.security.Key key = ks.getKey(alias, null);
            Certificate cert = ks.getCertificate(alias);
            if (!(key instanceof PrivateKey) || cert == null) {
                call.reject("Enrollment key is not available on this phone.");
                return;
            }
            byte[] fingerprint = java.security.MessageDigest.getInstance("SHA-256").digest(cert.getPublicKey().getEncoded());
            if (!java.security.MessageDigest.isEqual(fingerprint, hexToBytes(androidHash))) {
                call.reject("Enrollment fingerprint mismatch.");
                return;
            }
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign((PrivateKey) key);
            String transcript = "bliss.android.e2ee-pair.v1|" + origin + "|" + deviceId + "|" + e2eeId + "|" + id + "|" + challenge + "|" + androidHash + "|" + e2eeHash;
            signature.update(transcript.getBytes(StandardCharsets.UTF_8));
            JSObject out = new JSObject();
            out.put("signature", Base64.encodeToString(signature.sign(), Base64.NO_WRAP));
            call.resolve(out);
        } catch (Exception e) {
            call.reject("Could not sign the pairing proof on this phone.");
        }
    }

    // Inspect only the caller's bounded server-listed enrollment IDs. Do
    // not enumerate the Keystore or expose public/private key material.
    @PluginMethod
    public synchronized void getDeviceProofKeyStatus(PluginCall call) {
        JSArray ids = call.getArray("deviceIds");
        if (ids == null || ids.length() > 10) {
            call.reject("Invalid enrollment list.");
            return;
        }
        try {
            java.util.LinkedHashSet<String> requested = new java.util.LinkedHashSet<>();
            for (int i = 0; i < ids.length(); i++) {
                String id = ids.getString(i);
                if (!id.matches("ad_[0-9a-f]{20}") || !requested.add(id)) {
                    call.reject("Invalid enrollment ID.");
                    return;
                }
            }
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            JSArray present = new JSArray();
            for (String id : requested) {
                String alias = "bliss_device_enroll_v2_" + id.substring(3);
                if (ks.containsAlias(alias)) {
                    present.put(id);
                }
            }
            JSObject out = new JSObject();
            out.put("presentDeviceIds", present);
            call.resolve(out);
        } catch (Exception e) {
            call.reject("Could not check local enrollment keys.");
        }
    }

    @PluginMethod
    public synchronized void removeDeviceProofKey(PluginCall call) {
        String id = call.getString("deviceId");
        if (id == null || !id.matches("ad_[0-9a-f]{20}")) {
            call.reject("Invalid device enrollment.");
            return;
        }
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            ks.deleteEntry("bliss_device_enroll_v2_" + id.substring(3));
            call.resolve();
        } catch (Exception e) {
            call.reject("Could not remove local device key.");
        }
    }

    @PluginMethod
    public void getAppVersion(PluginCall call) {
        try {
            PackageInfo info = getContext().getPackageManager().getPackageInfo(getContext().getPackageName(), 0);
            JSObject out = new JSObject();
            out.put("versionName", info.versionName != null ? info.versionName : "0.0.0");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                out.put("versionCode", info.getLongVersionCode());
            } else {
                out.put("versionCode", (long) info.versionCode);
            }
            call.resolve(out);
        } catch (Exception e) {
            call.reject("Could not read app version.");
        }
    }

    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            data[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                + Character.digit(hex.charAt(i + 1), 16));
        }
        return data;
    }
}
