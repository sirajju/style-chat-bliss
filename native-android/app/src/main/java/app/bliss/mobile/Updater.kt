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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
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
    data class Available(val version: String, val megabytes: Int) : UpdateState // on mobile data: download on request
    data class Downloading(val version: String, val percent: Int) : UpdateState
    data class Ready(val version: String) : UpdateState            // installing, or waiting for the person to confirm
    data class Waiting(val version: String) : UpdateState          // installs by itself once Bliss has been left alone
    data class NeedsPermission(val version: String) : UpdateState  // "Install unknown apps" is off for Bliss
    data class Failed(val version: String, val reason: String = "") : UpdateState
}

internal enum class UpdateStep { Install, Wait, NextOpen }

/** With a verified download at hand. Installing closes Bliss, so a silent one waits until nobody is using it, unless asked for [now]. */
internal fun updateStep(silent: Boolean, foreground: Boolean, now: Boolean): UpdateStep = when {
    silent && !(now && foreground) -> UpdateStep.Wait
    foreground -> UpdateStep.Install
    else -> UpdateStep.NextOpen // Android's dialog can only open over Bliss
}

/** How long a silent install still has to wait, for a Bliss last used at [left]. Unknown, or a clock that was set back: the whole time. */
internal fun quietWait(now: Long, left: Long, wait: Long): Long = if (left <= 0 || left > now) wait else (wait - (now - left)).coerceAtLeast(0)

/**
 * How long a silent install waits now. [closed]: Bliss was swiped away from the recent apps, so nobody is coming back to it in a moment.
 * While it is [foreground] the whole time again: the job stays on, since Android may end Bliss without ever telling it was left.
 */
internal fun installWait(foreground: Boolean, closed: Boolean, now: Long, left: Long, wait: Long): Long =
    if (foreground) wait else if (closed) 0 else quietWait(now, left, wait)

/** Update files Bliss can delete: anything for this version or older, and partial downloads of other releases. */
internal fun staleUpdateFiles(names: List<String>, installedCode: Int, keepPrefix: String?): List<String> = names.filter { name ->
    val code = Regex("^bliss-(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull()
    code == null || code <= installedCode || (keepPrefix != null && !name.startsWith(keepPrefix))
}

/**
 * Keeps the app current, like a store would: each time Bliss comes to the front it asks its server for the latest
 * build, downloads a newer one (on Wi-Fi by itself, on mobile data when asked), checks it against the server's
 * SHA-256 and installs it. On Android 12 and newer that happens silently, as soon as the person has closed Bliss, or a minute after they left it
 * ([QuietUpdateJob]); otherwise Android's dialog asks while Bliss is on screen. Android refuses an update not signed with the same key.
 * The download runs outside any screen, so leaving the app doesn't cancel it, and an interrupted download
 * resumes where it stopped. The server tells phones about a new release with a push ([told]), so it also comes while Bliss isn't used;
 * should that push get lost, [UpdateCheckJob] looks every few hours. Neither shows anything;
 * while it is, a quiet notification shows the download ([UpdateNotice]). Update files are deleted once installed or when an install fails.
 */
internal object AppUpdater {
    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    internal val inFront = MutableStateFlow(false)
    var foreground: Boolean
        get() = inFront.value
        set(value) { inFront.value = value }
    /** True while closing Bliss would lose something. Set by the open app; nothing to lose when it isn't running. */
    @Volatile var busy: (() -> Boolean)? = null
    @Volatile private var lastCheck = 0L
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: kotlinx.coroutines.Job? = null
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    /** Bliss came to the front: tidy old files, install a finished download, or look for a newer build. */
    fun start(context: Context, origin: String?, force: Boolean = false, mobileData: Boolean = false) {
        val app = context.applicationContext
        if (!BuildConfig.AUTO_UPDATE || origin.isNullOrBlank() || !origin.startsWith("https://")) return
        if (job?.isActive == true) return
        val now = force && state.value is UpdateState.Waiting
        job = scope.launch {
            // "Tap to install now" needs no server: the file is already here and checked.
            if (now) ready(app)?.let { deliver(app, it, versionOf(app, it), now = true); return@launch }
            clean(app, keepPrefix = null, everythingButLatest = true)
            if (state.value is UpdateState.NeedsPermission) { resumeInstall(app); return@launch }
            check(app, origin, force, mobileData)
        }
    }

    /** A push from the server: there is a newer Bliss. Look now, however recent the last check was. */
    fun told(context: Context) {
        val app = context.applicationContext
        lastCheck = 0
        if (!foreground) UpdateCheckJob.now(app)
        // In use: download now and install after it's left. Where Android has to ask, not in the middle of something: at the next opening.
        else if (silent(app)) start(app, origin(app))
    }

    /**
     * Looks for a newer build while Bliss isn't in use and downloads it, showing nothing. Only where it can also be installed
     * without asking: otherwise the next opening does it. False when it didn't work out and is worth another try.
     */
    internal suspend fun checkQuietly(context: Context): Boolean {
        val app = context.applicationContext
        val origin = origin(app)
        if (!BuildConfig.AUTO_UPDATE || foreground || !origin.startsWith("https://") || !silent(app)) return true
        // Begun while Bliss was open: stay until it's done, or Android may stop it halfway.
        job?.takeIf { it.isActive }?.let { it.join(); return state.value !is UpdateState.Failed }
        var done = false
        val mine = scope.launch {
            clean(app, keepPrefix = null, everythingButLatest = true)
            done = check(app, origin, force = false, mobileData = false)
            // Nobody asked, so nobody hears that it didn't work: the next check carries on where this one stopped.
            if (!foreground && state.value is UpdateState.Failed) state.value = UpdateState.Idle
        }
        job = mine
        try { mine.join() }
        catch (e: kotlinx.coroutines.CancellationException) {
            // Android ended the job. If Bliss was opened meanwhile the download is its own now and goes on.
            if (!foreground) { mine.cancel(); state.value = UpdateState.Idle; lastCheck = 0 }
            throw e
        }
        return done
    }

    /** False when the server couldn't be reached or the download didn't finish. */
    private suspend fun check(context: Context, origin: String, force: Boolean, mobileData: Boolean): Boolean {
        val pending = ready(context)
        if (!force && pending == null && System.currentTimeMillis() - lastCheck < 30 * 60_000) return true
        if (force) state.value = UpdateState.Checking
        val release = try {
            fetchRelease(origin)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) {
            if (force) state.value = UpdateState.Failed("", "Couldn't reach the server")
            return false
        }
        lastCheck = System.currentTimeMillis()
        if (release == null || release.code <= BuildConfig.VERSION_CODE) {
            clean(context, keepPrefix = null)
            if (force) state.value = UpdateState.UpToDate
            return true
        }
        // Updates download by themselves on any connection (resumable), then install when Bliss is open.
        val apk = downloadWithRetries(context, release, origin) ?: run { lastCheck = 0; return false }
        deliver(context, apk, release.version)
        return true
    }

    private fun deliver(context: Context, apk: File, version: String, now: Boolean = false) {
        when (updateStep(silent(context), foreground, now)) {
            UpdateStep.Install -> install(context, apk, version)
            UpdateStep.NextOpen -> state.value = UpdateState.Idle
            UpdateStep.Wait -> {
                state.value = UpdateState.Waiting(version)
                // Left alone long enough already: now, while Android lets Bliss run. It could hold a later job back for hours.
                val wait = installWait(context)
                if (wait > 0) QuietUpdateJob.schedule(context, wait)
                else if (!installQuietly(context)) QuietUpdateJob.schedule(context)
            }
        }
    }

    /** Whether Android lets Bliss update itself without asking. Some phones ask anyway: then this version keeps to the dialog. */
    fun silent(context: Context) = Build.VERSION.SDK_INT >= 31 &&
        context.checkSelfPermission(android.Manifest.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
        context.packageManager.canRequestPackageInstalls() && !notes(context).getBoolean(asks, false)

    private val asks = "asks.${BuildConfig.VERSION_CODE}"
    private fun notes(context: Context) = context.getSharedPreferences("updates", 0)

    /**
     * A quiet install didn't go through: Android wanted to ask, or the person said no to Google Play Protect, which checks
     * builds it hasn't seen and shows its own dialog. Never try again behind their back: this version asks when Bliss is open.
     */
    internal fun askNextTime(context: Context, session: Int) {
        notes(context).edit().clear().putBoolean(asks, true).apply()
        runCatching { context.packageManager.packageInstaller.abandonSession(session) }
        state.value = UpdateState.Idle
    }

    /** No longer among the recent apps. */
    private fun closed(context: Context) =
        runCatching { context.getSystemService(android.app.ActivityManager::class.java).appTasks.isEmpty() }.getOrDefault(false)

    internal fun installWait(context: Context) =
        installWait(foreground, closed(context), System.currentTimeMillis(), notes(context).getLong("left", 0), QuietUpdateJob.WAIT)

    fun opened(context: Context) {
        foreground = true
        UpdateNotice.follow(context.applicationContext, scope)
        UpdateCheckJob.schedule(context)
        QuietUpdateJob.cancel(context)
        scope.launch { if (silent(context) && ready(context) != null) QuietUpdateJob.schedule(context) }
    }

    /** Bliss may be about to be closed: swiped away right from the recent apps, it hears nothing more than this. */
    fun paused(context: Context) {
        val app = context.applicationContext
        if (BuildConfig.AUTO_UPDATE && silent(app) && ready(app) != null) QuietUpdateJob.soon(app)
    }

    fun left(context: Context) {
        foreground = false
        val app = context.applicationContext
        notes(app).edit().putLong("left", System.currentTimeMillis()).apply()
        if (!BuildConfig.AUTO_UPDATE || !silent(app)) return
        if (ready(app) != null) { QuietUpdateJob.soon(app); QuietUpdateJob.schedule(app) }
        // Closing Bliss would end the download with it; a job carries it on.
        else if (state.value is UpdateState.Downloading) UpdateCheckJob.now(app)
    }

    /** Runs once Bliss was closed or left. False when something still needs it: try again later. */
    internal fun installQuietly(context: Context): Boolean {
        if (foreground || !silent(context)) return true
        val apk = ready(context) ?: return true
        if (busy?.invoke() == true || IncomingCallService.ringingId != null || OngoingCall.active) return false
        install(context, apk, versionOf(context, apk), quiet = true)
        return true
    }

    private fun versionOf(context: Context, apk: File) =
        runCatching { context.packageManager.getPackageArchiveInfo(apk.path, 0)?.versionName }.getOrNull().orEmpty()

    private fun fetchRelease(origin: String): AppRelease? =
        client.newCall(Request.Builder().url(origin.trimEnd('/') + "/api/platform").build()).execute().use {
            check(it.isSuccessful)
            releaseFrom(JSONObject(it.body!!.string()), origin)
        }

    /** A complete, verified download waiting to be installed (for [release], or any newer than this app). */
    private fun ready(context: Context, release: AppRelease? = null): File? {
        val dir = File(context.cacheDir, "updates")
        val files = dir.listFiles { f -> f.name.endsWith(".apk") }.orEmpty()
        return if (release != null) files.firstOrNull { it.name == apkName(release) && it.length() == release.size }
        else files.filter { (Regex("^bliss-(\\d+)").find(it.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0) > BuildConfig.VERSION_CODE }
            .maxByOrNull { it.lastModified() }
    }

    private fun apkName(r: AppRelease) = "bliss-${r.code}-${r.sha256.take(12)}.apk"
    private fun partName(r: AppRelease) = "bliss-${r.code}-${r.sha256.take(12)}.part"

    private suspend fun downloadWithRetries(context: Context, first: AppRelease, origin: String): File? {
        var release = first
        var reason = ""
        for (attempt in 0 until 4) {
            try {
                return download(context, release)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: FingerprintMismatch) {
                // The server may have published a newer build mid-download: start again with what it offers now.
                reason = "The download didn't match the server's fingerprint"
                runCatching { File(File(context.cacheDir, "updates"), partName(release)).delete() }
                release = runCatching { fetchRelease(origin) }.getOrNull()?.takeIf { it.code > BuildConfig.VERSION_CODE } ?: break
            } catch (_: Exception) {
                reason = "The download was interrupted"
                kotlinx.coroutines.delay(listOf(3_000L, 15_000L, 60_000L, 0L)[attempt])
            }
        }
        state.value = UpdateState.Failed(release.version, reason)
        clean(context, keepPrefix = partName(release).removeSuffix(".part")) // keep the partial file to resume later
        return null
    }

    private class FingerprintMismatch : Exception()

    private suspend fun download(context: Context, release: AppRelease): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, apkName(release))
        if (file.length() == release.size && sha256(file) == release.sha256) return file
        clean(context, keepPrefix = partName(release).removeSuffix(".part"))
        val part = File(dir, partName(release))
        val digest = MessageDigest.getInstance("SHA-256")
        var done = part.length().takeIf { it in 1 until release.size } ?: 0L
        if (done == 0L) part.delete() else part.inputStream().use { input -> // carry on from where it stopped
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        state.value = UpdateState.Downloading(release.version, (done * 100 / release.size).toInt())
        val request = Request.Builder().url(release.url).apply { if (done > 0) header("Range", "bytes=$done-") }.build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            if (done > 0 && response.code != 206) { done = 0; digest.reset(); part.delete() } // server sent it all again
            val body = response.body!!
            body.byteStream().use { input ->
                java.io.FileOutputStream(part, done > 0).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        currentCoroutineContext().ensureActive()
                        done += n
                        if (done > release.size) throw FingerprintMismatch()
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        val percent = (done * 100 / release.size).toInt()
                        if (percent != shown) { shown = percent; state.value = UpdateState.Downloading(release.version, percent) }
                    }
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (done != release.size) throw java.io.IOException("short download")
            if (hex != release.sha256) throw FingerprintMismatch()
        }
        check(part.renameTo(file))
        return file
    }

    fun install(context: Context, apk: File, version: String, quiet: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            state.value = UpdateState.NeedsPermission(version)
            return
        }
        state.value = UpdateState.Ready(version)
        val installer = context.packageManager.packageInstaller
        // One install at a time: drop any session an earlier attempt left behind.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(
                // Without a dialog Bliss would just vanish: only when it's closed, or the person tapped "install now".
                if (silent(context)) PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED else PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("bliss.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // Opened again while the file was being copied: leave it for the next time.
                if (quiet && foreground) { session.abandon(); state.value = UpdateState.Waiting(version); return }
                val status = Intent(context, UpdateReceiver::class.java).setPackage(context.packageName).putExtra("quiet", quiet)
                    .putExtra("version", version).putExtra("file", apk.name)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            apk.delete()
            state.value = UpdateState.Failed(version, "Android couldn't start the install")
        }
    }

    /** Retry after the person allowed installs from Bliss. */
    private fun resumeInstall(context: Context) {
        val version = (state.value as? UpdateState.NeedsPermission)?.version ?: return
        val apk = ready(context) ?: run { state.value = UpdateState.Idle; return }
        deliver(context, apk, version)
    }

    /** The install finished or failed: the downloaded file is no longer needed (kept only if the person said "not now"). */
    internal fun finished(context: Context, file: String?, keep: Boolean) {
        if (keep || file.isNullOrBlank() || file.contains('/')) return
        runCatching { File(File(context.cacheDir, "updates"), file).delete() }
    }

    private fun clean(context: Context, keepPrefix: String?, everythingButLatest: Boolean = false) {
        val dir = File(context.cacheDir, "updates")
        val names = dir.list()?.toList().orEmpty()
        val keep = if (everythingButLatest) null else keepPrefix
        val stale = if (everythingButLatest) staleUpdateFiles(names, BuildConfig.VERSION_CODE, null)
            else names.filter { keep == null || !it.startsWith(keep) }
        stale.forEach { runCatching { File(dir, it).delete() } }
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

/**
 * Installs a waiting update: within seconds once Bliss was closed from the recent apps, otherwise after a minute away, so that
 * picking a photo or reading a code in another app doesn't find Bliss restarted. A call, an upload or a draft puts it off.
 */
class QuietUpdateJob : android.app.job.JobService() {
    companion object {
        private const val ID = 1321
        private const val SOON = 1324
        const val WAIT = 60_000L

        fun schedule(context: Context, wait: Long = WAIT) = plan(context, ID, wait)

        /** One early look whether Bliss was closed; if it wasn't, the other job does it later. */
        fun soon(context: Context) = plan(context, SOON, 4_000)

        private fun plan(context: Context, id: Int, wait: Long) {
            val scheduler = context.getSystemService(android.app.job.JobScheduler::class.java) ?: return
            val job = android.app.job.JobInfo.Builder(id, android.content.ComponentName(context, QuietUpdateJob::class.java))
                .setMinimumLatency(wait).setBackoffCriteria(WAIT, android.app.job.JobInfo.BACKOFF_POLICY_LINEAR).setPersisted(true).build()
            runCatching { scheduler.schedule(job) }
        }

        fun cancel(context: Context) { context.getSystemService(android.app.job.JobScheduler::class.java)?.run { cancel(SOON); cancel(ID) } }
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        scope.launch {
            val wait = AppUpdater.installWait(applicationContext)
            if (wait <= 0) jobFinished(params, !AppUpdater.installQuietly(applicationContext))
            else {
                jobFinished(params, false)
                if (params.jobId == ID) schedule(applicationContext, wait)
            }
        }
        return true
    }

    override fun onStopJob(params: android.app.job.JobParameters) = false
}

/** Right after the server's push ([now]), and every few hours in case one got lost, while nobody is using Bliss: is there a newer one? Downloads it in silence; [QuietUpdateJob] installs it. */
class UpdateCheckJob : android.app.job.JobService() {
    companion object {
        private const val ID = 1322
        private const val NOW = 1323
        private const val HOUR = 60 * 60_000L

        /** The server says there is one: at once (expedited where Android allows it), and again later if the connection fails. */
        fun now(context: Context) {
            if (!BuildConfig.AUTO_UPDATE) return
            val scheduler = context.getSystemService(android.app.job.JobScheduler::class.java) ?: return
            val job = android.app.job.JobInfo.Builder(NOW, android.content.ComponentName(context, UpdateCheckJob::class.java))
                .setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_NOT_ROAMING).setPersisted(true)
            if (Build.VERSION.SDK_INT >= 31) job.setExpedited(true)
            val scheduled = runCatching { scheduler.schedule(job.build()) }.getOrNull()
            if (scheduled != android.app.job.JobScheduler.RESULT_SUCCESS && Build.VERSION.SDK_INT >= 31)
                runCatching { scheduler.schedule(job.setExpedited(false).build()) } // out of expedited quota
        }

        /** Kept across restarts and updates. Any connection but roaming, like the check when Bliss opens; it waits for a charged-enough battery. */
        fun schedule(context: Context) {
            if (!BuildConfig.AUTO_UPDATE) return
            val scheduler = context.getSystemService(android.app.job.JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(ID) != null) return
            val job = android.app.job.JobInfo.Builder(ID, android.content.ComponentName(context, UpdateCheckJob::class.java))
                .setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_NOT_ROAMING).setRequiresBatteryNotLow(true)
                .setPeriodic(6 * HOUR, 2 * HOUR).setPersisted(true).build()
            runCatching { scheduler.schedule(job) }
        }
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var work: kotlinx.coroutines.Job? = null

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        if (AppUpdater.foreground) return false
        work = scope.launch {
            var done = true
            try { done = AppUpdater.checkQuietly(applicationContext) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("BlissUpdate", "background check stopped: ${e.javaClass.simpleName}") }
            jobFinished(params, !done && params.jobId == NOW)
        }
        return true
    }

    /** What was downloaded so far stays; the next round carries on from there. */
    override fun onStopJob(params: android.app.job.JobParameters): Boolean { work?.cancel(); return params.jobId == NOW }
}

/** The percentage to show in a notification, or null for none: only a download, and only while Bliss is being used. */
internal fun noticeFor(state: UpdateState, inFront: Boolean): UpdateState.Downloading? = (state as? UpdateState.Downloading)?.takeIf { inFront }

/** "Downloading update" with its progress, while Bliss is in use. Silent, and gone when the download ends or Bliss is left. */
internal object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val ID = 6
    private var following = false

    @Synchronized fun follow(context: Context, scope: kotlinx.coroutines.CoroutineScope) {
        if (following) return
        following = true
        scope.launch {
            // Conflated: Android drops notifications that come faster than a few per second, so only the latest is shown.
            combine(AppUpdater.state, AppUpdater.inFront, ::noticeFor).distinctUntilChanged().conflate().collect {
                runCatching { show(context, it) }
                kotlinx.coroutines.delay(400)
            }
        }
    }

    fun visible(context: Context) = Alerts.allowed(context) && context.getSystemService(android.app.NotificationManager::class.java)
        ?.getNotificationChannel(CHANNEL)?.importance != android.app.NotificationManager.IMPORTANCE_NONE

    private fun show(context: Context, download: UpdateState.Downloading?) {
        val manager = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        if (download == null) { manager.cancel(ID); return }
        manager.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "App updates", android.app.NotificationManager.IMPORTANCE_LOW)
            .apply { setShowBadge(false) })
        if (!visible(context)) return
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(ID, android.app.Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.alert)
            .setContentTitle("Downloading update").setContentText("Bliss ${download.version} · ${download.percent}%")
            .setProgress(100, download.percent, download.percent == 0).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(android.app.Notification.CATEGORY_PROGRESS).setContentIntent(open)
            // Should Android end Bliss mid-download, nothing is left behind.
            .setTimeoutAfter(2 * 60_000L).build())
    }
}

/** The system's answer to an install: confirm with the person when Android needs it, otherwise report and tidy up. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val version = intent.getStringExtra("version").orEmpty()
        val file = intent.getStringExtra("file")
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_SUCCESS && intent.getBooleanExtra("quiet", false)) {
            AppUpdater.askNextTime(context, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0))
            return
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
                AppUpdater.state.value = UpdateState.Ready(version)
            }
            PackageInstaller.STATUS_SUCCESS -> { AppUpdater.finished(context, file, keep = false); AppUpdater.state.value = UpdateState.Idle }
            // The person said "not now": keep the file so the next open installs without downloading again.
            PackageInstaller.STATUS_FAILURE_ABORTED -> AppUpdater.state.value = UpdateState.Idle
            else -> {
                AppUpdater.finished(context, file, keep = false)
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                AppUpdater.state.value = UpdateState.Failed(version, when (status) {
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android refused this build"
                    else -> "Android stopped the install" + if (detail.isNotBlank()) " (${detail.take(60)})" else ""
                })
            }
        }
    }
}

/** A slim bar at the top while an update downloads or waits, like WhatsApp's in-app update strip. */
@Composable
internal fun UpdateBar() {
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val s = state
    // The download has its own notification; with notifications off, this strip shows it. The install that follows stays silent.
    val hidden = s is UpdateState.Waiting || s is UpdateState.Downloading && remember(s.version) { AppUpdater.silent(context) && UpdateNotice.visible(context) }
    AnimatedVisibility(!hidden && s !is UpdateState.Idle && s !is UpdateState.Checking && s !is UpdateState.UpToDate && !(s is UpdateState.Failed && s.version.isEmpty())) {
        Row(Modifier.fillMaxWidth().background(emerald.copy(alpha = .12f)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val text = when (s) {
                is UpdateState.Downloading -> "Downloading Bliss ${s.version}… ${s.percent}%"
                is UpdateState.Ready -> "Installing Bliss ${s.version}"
                is UpdateState.NeedsPermission -> "Bliss ${s.version} is ready. Allow Bliss to install updates."
                is UpdateState.Failed -> "Couldn't update to Bliss ${s.version}" + if (s.reason.isNotBlank()) ". ${s.reason}." else ""
                is UpdateState.Available -> "Bliss ${s.version} is available (${s.megabytes} MB)"
                else -> ""
            }
            Column(Modifier.weight(1f)) {
                Text(text, style = webType.bodySmall, fontWeight = FontWeight.Medium)
                if (s is UpdateState.Downloading) LinearProgressIndicator(progress = { s.percent / 100f },
                    Modifier.fillMaxWidth().padding(top = 6.dp), color = emerald)
            }
            when (s) {
                is UpdateState.NeedsPermission -> TextButton({
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) { Text("Allow") }
                is UpdateState.Failed -> Row {
                    TextButton({ AppUpdater.state.value = UpdateState.Idle; AppUpdater.start(context, origin(context), force = true, mobileData = true) }) { Text("Try again") }
                    TextButton({ AppUpdater.state.value = UpdateState.Idle }) { Text("Dismiss") }
                }
                is UpdateState.Available -> TextButton({ AppUpdater.start(context, origin(context), force = true, mobileData = true) }) { Text("Download") }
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
    is UpdateState.Waiting -> "${state.version} installs when you close Bliss. Tap to install it now"
    is UpdateState.NeedsPermission -> "${state.version} is ready: allow Bliss to install updates"
    is UpdateState.Failed -> if (state.version.isEmpty()) "Couldn't reach the server. Tap to try again" else "Couldn't update to ${state.version}. Tap to try again"
    is UpdateState.Available -> "${state.version} is available (${state.megabytes} MB). Tap to download"
}

/** The server this app talks to, for update checks. */
internal fun origin(context: Context): String =
    context.getSharedPreferences("connection", 0).getString("server", null) ?: BuildConfig.DEFAULT_SERVER
