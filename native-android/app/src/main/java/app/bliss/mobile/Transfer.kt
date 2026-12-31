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

/**
 * One tap of Send with attachments: its files go out one after another, beside whatever else is uploading.
 * Its X stops only this one, whichever file it has got to.
 */
internal class Outgoing(val key: String, val chat: String) {
    /** 0 while the file is being prepared or waits for its turn. */
    val percent = MutableStateFlow(0)
    private var ticket: TransferTicket? = null
    private var stop = false
    val stopped @Synchronized get() = stop

    /** A fresh ticket for the next file. */
    @Synchronized fun next(): TransferTicket {
        if (stop) throw TransferStopped()
        percent.value = 0
        return TransferTicket().also { ticket = it }
    }

    fun cancel() {
        val current = synchronized(this) { stop = true; ticket }
        current?.cancel()
    }
}

/** What an [Outgoing] still has to send, shown in its bubble. */
internal data class Upload(val job: Outgoing, val draft: Draft)

/** How many attachments upload at once: enough that a photo never waits for a video, without choking a slow connection. */
internal const val UPLOADS_AT_ONCE = 3

internal class TransferRetry(val chat: String, val message: String? = null,
                             val destination: Uri? = null, val draft: Draft? = null)

/**
 * The open chat with what the server just returned for it. Only the conversation is taken over: everything else on
 * screen may have moved on meanwhile, and so may the chat itself, so messages newer than the answer stay.
 */
internal fun Screen.reloaded(fresh: Screen): Screen {
    val last = fresh.entries.lastOrNull()?.id?.toLongOrNull() ?: 0L
    return copy(chats = fresh.chats, selected = fresh.selected, members = fresh.members, security = fresh.security,
        reports = fresh.reports, older = fresh.older,
        entries = fresh.entries + entries.filter { (it.id.toLongOrNull() ?: 0L) > last })
}

internal fun IOException.canRetryTransfer() = when (this) {
    is SSLException -> false
    is ApiFailure -> status in setOf(408, 500, 502, 503, 504)
    else -> true
}
