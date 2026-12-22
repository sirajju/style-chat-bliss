package app.bliss.mobile

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*

internal class AppLock(private val activity: MainActivity) {
    private val prefs = activity.getSharedPreferences("app-lock", 0)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var locked by mutableStateOf(enabled)
        private set
    var error by mutableStateOf("")
        private set
    private var pending: Boolean? = null
    private var signal: CancellationSignal? = null
    private val credential = activity.activityResultRegistry.register(
        "bliss.screen-lock", activity, ActivityResultContracts.StartActivityForResult()
    ) {
        complete(it.resultCode == Activity.RESULT_OK)
    }

    private fun complete(success: Boolean) {
        val next = pending ?: return
        pending = null
        signal = null
        if (!success) {
            error = "Authentication cancelled. Try again."
            return
        }
        enabled = next
        prefs.edit().putBoolean("enabled", next).apply()
        protect()
        locked = false
        error = ""
    }

    // Debug builds only: `adb shell setprop debug.bliss.capture 1` allows screenshots for UI testing.
    private fun debugCapture() = (activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
        runCatching { Runtime.getRuntime().exec(arrayOf("getprop", "debug.bliss.capture")).inputStream.bufferedReader().readText().trim() == "1" }.getOrDefault(false)

    fun protect() {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        if (enabled && !debugCapture()) activity.window.addFlags(flag) else activity.window.clearFlags(flag)
    }

    fun background() {
        if (enabled) locked = true
        signal?.let {
            signal = null
            pending = null
            it.cancel()
        }
    }

    @Suppress("DEPRECATION")
    fun authenticate(next: Boolean) {
        if (pending != null) return
        error = ""
        pending = next
        try {
            val manager = checkNotNull(activity.getSystemService(KeyguardManager::class.java))
            check(manager.isDeviceSecure)
            if (Build.VERSION.SDK_INT >= 30) {
                val request = CancellationSignal()
                signal = request
                BiometricPrompt.Builder(activity).setTitle("Authenticate for Bliss")
                    .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                    .build().authenticate(request, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (signal === request) complete(true)
                        }
                        override fun onAuthenticationError(code: Int, message: CharSequence) {
                            if (signal === request) {
                                complete(false)
                                error = message.toString()
                            }
                        }
                    })
            } else {
                credential.launch(checkNotNull(manager.createConfirmDeviceCredentialIntent("Unlock Bliss", null)))
            }
        } catch (_: Exception) {
            complete(false)
            error = "Check your device screen lock in Android settings."
        }
    }
}
