package app.bliss.messenger;

import android.app.Activity;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.credentials.CreateCredentialResponse;
import androidx.credentials.CreatePublicKeyCredentialRequest;
import androidx.credentials.CreatePublicKeyCredentialResponse;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.GetPublicKeyCredentialOption;
import androidx.credentials.PublicKeyCredential;
import androidx.credentials.exceptions.CreateCredentialCancellationException;
import androidx.credentials.exceptions.CreateCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Native passkey bridge powered by AndroidX Credential Manager.
 * Requires the server's RP ID domain to serve /.well-known/assetlinks.json
 * matching app.bliss.messenger and the APK signing certificate SHA-256.
 */
@CapacitorPlugin(name = "BlissPasskey")
public class BlissPasskeyPlugin extends Plugin {
    private boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    private String friendlyError(String raw, String fallback) {
        if (raw == null || raw.trim().isEmpty()) return fallback;
        String lower = raw.toLowerCase();
        if (lower.contains("asset link") || lower.contains("origin") || lower.contains("rp id") || lower.contains("relying party")) {
            return "Android passkeys require HTTPS and /.well-known/assetlinks.json configured on your Bliss server.";
        }
        return raw;
    }

    @PluginMethod
    public void isAvailable(PluginCall call) {
        JSObject out = new JSObject();
        if (!supported()) {
            out.put("available", false);
            out.put("reason", "Passkeys require Android 9 or newer.");
            call.resolve(out);
            return;
        }
        try {
            CredentialManager.create(getContext());
            out.put("available", true);
            out.put("reason", "");
        } catch (RuntimeException err) {
            out.put("available", false);
            out.put("reason", "Android Credential Manager is unavailable on this device.");
        }
        call.resolve(out);
    }

    @PluginMethod
    public void createPasskey(PluginCall call) {
        if (!supported()) {
            JSObject out = new JSObject();
            out.put("message", "Passkeys require Android 9 or newer.");
            call.resolve(out);
            return;
        }
        String requestJson = call.getString("requestJson", "");
        if (requestJson.trim().isEmpty()) {
            call.reject("Missing passkey registration request.");
            return;
        }
        Activity activity = getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            call.reject("Activity unavailable.");
            return;
        }
        activity.runOnUiThread(() -> {
            try {
                CredentialManager manager = CredentialManager.create(activity);
                CreatePublicKeyCredentialRequest request = new CreatePublicKeyCredentialRequest(requestJson);
                manager.createCredentialAsync(
                    activity,
                    request,
                    null,
                    ContextCompat.getMainExecutor(activity),
                    new CredentialManagerCallback<CreateCredentialResponse, CreateCredentialException>() {
                        @Override
                        public void onResult(@NonNull CreateCredentialResponse response) {
                            JSObject out = new JSObject();
                            if (response instanceof CreatePublicKeyCredentialResponse) {
                                out.put("responseJson", ((CreatePublicKeyCredentialResponse) response).getRegistrationResponseJson());
                            } else {
                                out.put("message", "Unexpected passkey response.");
                            }
                            call.resolve(out);
                        }

                        @Override
                        public void onError(@NonNull CreateCredentialException error) {
                            JSObject out = new JSObject();
                            if (error instanceof CreateCredentialCancellationException) {
                                out.put("cancelled", true);
                            } else {
                                out.put("message", friendlyError(error.getMessage(), "Could not create a passkey on this device."));
                            }
                            call.resolve(out);
                        }
                    }
                );
            } catch (RuntimeException err) {
                JSObject out = new JSObject();
                out.put("message", friendlyError(err.getMessage(), "Could not start passkey setup on this device."));
                call.resolve(out);
            }
        });
    }

    @PluginMethod
    public void getPasskey(PluginCall call) {
        if (!supported()) {
            JSObject out = new JSObject();
            out.put("message", "Passkeys require Android 9 or newer.");
            call.resolve(out);
            return;
        }
        String requestJson = call.getString("requestJson", "");
        if (requestJson.trim().isEmpty()) {
            call.reject("Missing passkey sign-in request.");
            return;
        }
        Activity activity = getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            call.reject("Activity unavailable.");
            return;
        }
        activity.runOnUiThread(() -> {
            try {
                CredentialManager manager = CredentialManager.create(activity);
                GetCredentialRequest request = new GetCredentialRequest.Builder()
                    .addCredentialOption(new GetPublicKeyCredentialOption(requestJson))
                    .build();
                manager.getCredentialAsync(
                    activity,
                    request,
                    null,
                    ContextCompat.getMainExecutor(activity),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override
                        public void onResult(@NonNull GetCredentialResponse response) {
                            JSObject out = new JSObject();
                            Credential credential = response.getCredential();
                            if (credential instanceof PublicKeyCredential) {
                                out.put("responseJson", ((PublicKeyCredential) credential).getAuthenticationResponseJson());
                            } else {
                                out.put("message", "Unexpected credential response.");
                            }
                            call.resolve(out);
                        }

                        @Override
                        public void onError(@NonNull GetCredentialException error) {
                            JSObject out = new JSObject();
                            if (error instanceof GetCredentialCancellationException) {
                                out.put("cancelled", true);
                            } else if (error instanceof NoCredentialException) {
                                out.put("noCredential", true);
                                out.put("message", "No passkey found for this server on this device.");
                            } else {
                                out.put("message", friendlyError(error.getMessage(), "Could not sign in with a passkey on this device."));
                            }
                            call.resolve(out);
                        }
                    }
                );
            } catch (RuntimeException err) {
                JSObject out = new JSObject();
                out.put("message", friendlyError(err.getMessage(), "Could not start passkey sign-in on this device."));
                call.resolve(out);
            }
        });
    }
}
