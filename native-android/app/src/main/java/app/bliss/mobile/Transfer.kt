package app.bliss.mobile

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import java.io.IOException
import javax.net.ssl.SSLException

internal class TransferStopped : IOException()

// One ticket per attachment, including its optional range request. A stale UI
// action cannot cancel a newer transfer or the subsequent message submission.
internal class TransferTicket {
    private var current: Call? = null
    private var stopped = false
    private var finished = false

    @Synchronized fun bind(call: Call) {
        if (stopped) throw TransferStopped()
        check(!finished)
        current = call
    }

    fun cancel() {
        val call = synchronized(this) {
            if (finished || stopped) return
            stopped = true
            current
        }
        call?.cancel()
    }

    val cancelled @Synchronized get() = stopped

    @Synchronized fun finish(): Boolean {
        current = null
        finished = true
        return !stopped
    }
}

internal class TransferControl {
    private val ticket = MutableStateFlow<TransferTicket?>(null)
    val active = ticket.asStateFlow()

    fun <T> run(work: (TransferTicket) -> T): T {
        val next = TransferTicket()
        // One transfer uses the slot at a time. The composer stays live during an upload now, so a
        // second transfer (e.g. a download tapped mid-upload) is refused clearly rather than asserting.
        if (!ticket.compareAndSet(null, next)) throw MessagingError("A file is still sending. Try again in a moment.")
        val result = runCatching { work(next) }
        val completed = next.finish()
        ticket.compareAndSet(next, null)
        val failure = result.exceptionOrNull()
        if (!completed && (failure == null || failure is IOException && failure !is ApiFailure))
            throw TransferStopped()
        return result.getOrThrow()
    }
}

internal class TransferRetry(val chat: String, val message: String? = null,
                             val destination: Uri? = null, val draft: Draft? = null)

internal fun IOException.canRetryTransfer() = when (this) {
    is SSLException -> false
    is ApiFailure -> status in setOf(408, 500, 502, 503, 504)
    else -> true
}
