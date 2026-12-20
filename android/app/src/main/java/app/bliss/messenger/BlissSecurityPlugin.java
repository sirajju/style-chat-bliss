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
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;

/**
 * Native Capacitor bridge for Bliss Android security capabilities (A1/A2/A3).
 */
@CapacitorPlugin(name = "BlissSecurity")
public class BlissSecurityPlugin extends Plugin {
    private static final String KEY_ALIAS = "bliss_device_attest_key_v1";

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
