package app.bliss.mobile

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A newer app the server offers: GET /platform → "android": {path, version, code, size, sha256}. */
internal data class AppRelease(val version: String, val code: Int, val size: Long, val sha256: String, val url: String)

internal fun releaseFrom(platform: JSONObject, origin: String): AppRelease? {
    val app = platform.optJSONObject("android") ?: return null
    if (app.optString("path") != "/download/bliss.apk") return null
    val code = app.optInt("code")
    val sha = app.optString("sha256")
    val size = app.optLong("size")
    if (code <= 0 || size <= 0 || !sha.matches(Regex("[0-9a-f]{64}"))) return null
    return AppRelease(app.optString("version").take(40), code, size, sha, origin.trimEnd('/') + "/download/bliss.apk")
}

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState                              // only for a check the person asked for
    data object UpToDate : UpdateState
    data class Downloading(val version: String, val percent: Int) : UpdateState
    data class Ready(val version: String) : UpdateState            // installing, or waiting for the person to confirm
    data class NeedsPermission(val version: String) : UpdateState  // "Install unknown apps" is off for Bliss
    data class Failed(val version: String) : UpdateState
}

/**
 * Keeps the app current, like a store would: each time Bliss opens it asks its server for the latest build,
 * downloads a newer one in the background, checks it against the server's SHA-256, and installs it.
 * Android itself refuses an update that isn't signed with the same key. After the first update Bliss is
 * the app's installer, so on Android 12+ later updates install without a prompt.
 */
internal object AppUpdater {
    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    private var lastCheck = 0L
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    suspend fun check(context: Context, origin: String?, force: Boolean = false) = withContext(Dispatchers.IO) {
        if (!BuildConfig.AUTO_UPDATE || origin.isNullOrBlank() || !origin.startsWith("https://")) return@withContext
        val busy = state.value is UpdateState.Downloading || state.value is UpdateState.Checking
        if (busy || (!force && System.currentTimeMillis() - lastCheck < 30 * 60_000)) return@withContext
        lastCheck = System.currentTimeMillis()
        if (force) state.value = UpdateState.Checking
        val answer = runCatching {
            client.newCall(Request.Builder().url(origin.trimEnd('/') + "/api/platform").build()).execute().use {
                check(it.isSuccessful)
                releaseFrom(JSONObject(it.body!!.string()), origin)
            }
        }
        if (answer.isFailure) {
            if (force) state.value = UpdateState.Failed("")
            return@withContext
        }
        val release = answer.getOrNull()
        if (release == null || release.code <= BuildConfig.VERSION_CODE) {
            clean(context, keep = null)
            if (force) state.value = UpdateState.UpToDate
            return@withContext
        }
        val apk = runCatching { download(context, release) }.getOrNull()
        if (apk == null) { state.value = UpdateState.Failed(release.version); return@withContext }
        install(context, apk, release.version)
    }

    private fun download(context: Context, release: AppRelease): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "bliss-${release.code}.apk")
        if (file.length() == release.size && sha256(file) == release.sha256) return file
        clean(context, keep = null)
        state.value = UpdateState.Downloading(release.version, 0)
        val part = File(dir, "bliss-${release.code}.part")
        client.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
            check(response.isSuccessful)
            val body = response.body!!
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        check(done <= release.size) { "larger than announced" }
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        state.value = UpdateState.Downloading(release.version, (done * 100 / release.size).toInt())
                    }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            check(done == release.size && hex == release.sha256) { "the download doesn't match the server's fingerprint" }
        }
        check(part.renameTo(file))
        return file
    }

    fun install(context: Context, apk: File, version: String) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            state.value = UpdateState.NeedsPermission(version)
            return
        }
        state.value = UpdateState.Ready(version)
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("bliss.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val status = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName).putExtra("version", version)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
        }
    }

    /** Retry after the person allowed installs from Bliss. */
    suspend fun resume(context: Context) = withContext(Dispatchers.IO) {
        val version = (state.value as? UpdateState.NeedsPermission)?.version ?: return@withContext
        val apk = File(context.cacheDir, "updates").listFiles { f -> f.name.endsWith(".apk") }?.maxByOrNull { it.lastModified() }
        if (apk != null) install(context, apk, version)
    }

    private fun clean(context: Context, keep: File?) {
        File(context.cacheDir, "updates").listFiles()?.filter { it != keep }?.forEach { it.delete() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** The system's answer to an install: confirm with the person when Android needs it, otherwise report. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val version = intent.getStringExtra("version").orEmpty()
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
                AppUpdater.state.value = UpdateState.Ready(version)
            }
            PackageInstaller.STATUS_SUCCESS -> AppUpdater.state.value = UpdateState.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> AppUpdater.state.value = UpdateState.Idle // the person said not now
            else -> AppUpdater.state.value = UpdateState.Failed(version)
        }
    }
}

/** A slim bar at the top while an update downloads or waits, like WhatsApp's in-app update strip. */
@Composable
internal fun UpdateBar() {
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val s = state
    AnimatedVisibility(s !is UpdateState.Idle && s !is UpdateState.Checking && s !is UpdateState.UpToDate && !(s is UpdateState.Failed && s.version.isEmpty())) {
        Row(Modifier.fillMaxWidth().background(Color(0xff00a884).copy(alpha = .12f)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val text = when (s) {
                is UpdateState.Downloading -> "Downloading Bliss ${s.version}… ${s.percent}%"
                is UpdateState.Ready -> "Installing Bliss ${s.version}"
                is UpdateState.NeedsPermission -> "Bliss ${s.version} is ready. Allow Bliss to install updates."
                is UpdateState.Failed -> "Couldn't update to Bliss ${s.version}"
                else -> ""
            }
            Column(Modifier.weight(1f)) {
                Text(text, style = webType.bodySmall, fontWeight = FontWeight.Medium)
                if (s is UpdateState.Downloading) LinearProgressIndicator(progress = { s.percent / 100f },
                    Modifier.fillMaxWidth().padding(top = 6.dp), color = Color(0xff00a884))
            }
            when (s) {
                is UpdateState.NeedsPermission -> TextButton({
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) { Text("Allow") }
                is UpdateState.Failed -> TextButton({ AppUpdater.state.value = UpdateState.Idle }) { Text("Dismiss") }
                else -> {}
            }
        }
    }
}

/** What Settings → App updates says under the version. */
internal fun updateDetail(state: UpdateState): String = "Bliss ${BuildConfig.VERSION_NAME} · " + when (state) {
    UpdateState.Idle -> "Tap to check for updates"
    UpdateState.Checking -> "Checking…"
    UpdateState.UpToDate -> "You're up to date"
    is UpdateState.Downloading -> "Downloading ${state.version}… ${state.percent}%"
    is UpdateState.Ready -> "Installing ${state.version}"
    is UpdateState.NeedsPermission -> "${state.version} is ready: allow Bliss to install updates"
    is UpdateState.Failed -> if (state.version.isEmpty()) "Couldn't reach the server. Tap to try again" else "Couldn't update to ${state.version}. Tap to try again"
}
