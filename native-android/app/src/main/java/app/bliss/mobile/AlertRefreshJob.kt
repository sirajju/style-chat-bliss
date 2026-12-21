package app.bliss.mobile

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import kotlinx.coroutines.*
import java.io.IOException
import java.util.UUID

internal fun retryAlertRefresh(error: Exception, now: Long, deadline: Long): Boolean =
    now < deadline && when (error) {
        is ApiFailure -> error.status in 500..599 || error.status in setOf(408, 429)
        is IOException, is java.util.concurrent.TimeoutException,
        is java.util.concurrent.ExecutionException -> true
        else -> false
    }

// Persist only an opaque job identifier and deadline. Resolve the current FCM token
// and session from their respective stores when Android grants network access.
class AlertRefreshJob : JobService() {
    companion object {
        private const val ID = 1301
        private val serial = kotlinx.coroutines.sync.Mutex()

        @Synchronized fun enqueue(context: Context) {
            val prefs = context.getSharedPreferences("alerts", 0)
            if (!prefs.contains("binding")) return
            val ticket = UUID.randomUUID().toString()
            val extras = PersistableBundle().apply {
                putString("ticket", ticket)
                putLong("deadline", System.currentTimeMillis() + 86_400_000L)
            }
            prefs.edit().putString("refresh", ticket).apply()
            val job = JobInfo.Builder(ID, ComponentName(context, AlertRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setExtras(extras)
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
            if (runCatching { context.getSystemService(JobScheduler::class.java)!!.schedule(job) }
                    .getOrNull() != JobScheduler.RESULT_SUCCESS) complete(context, ticket, false)
        }

        @Synchronized fun cancel(context: Context) {
            context.getSharedPreferences("alerts", 0).edit().remove("refresh").apply()
            context.getSystemService(JobScheduler::class.java)?.cancel(ID)
        }

        @Synchronized private fun complete(context: Context, ticket: String, success: Boolean) {
            val prefs = context.getSharedPreferences("alerts", 0)
            if (prefs.getString("refresh", null) == ticket)
                prefs.edit().putString("refresh", if (success) null else "failed").apply()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val ticket = params.extras.getString("ticket") ?: return false
        val deadline = params.extras.getLong("deadline")
        work = scope.launch {
            val retry = try {
                withContext(Dispatchers.IO) {
                    serial.lock()
                    try {
                        ensureActive()
                        Alerts(applicationContext).refresh(ticket)
                    } finally { serial.unlock() }
                }
                complete(applicationContext, ticket, true)
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val again = retryAlertRefresh(e, System.currentTimeMillis(), deadline)
                if (!again) complete(applicationContext, ticket, false)
                again
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return getSharedPreferences("alerts", 0).getString("refresh", null) == params.extras.getString("ticket")
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
