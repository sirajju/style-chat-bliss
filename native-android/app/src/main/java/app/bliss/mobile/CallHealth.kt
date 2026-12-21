package app.bliss.mobile

import java.io.IOException
import javax.net.ssl.SSLException

// Only retry read-only call polling. Never repeat accept, dial or SDP operations here.
internal fun retryCallPoll(error: IOException) = when (error) {
    is ApiFailure -> error.status in setOf(408, 500, 502, 503, 504)
    is SSLException -> false
    else -> true
}

// Times are elapsedRealtime milliseconds. A working media link and an authenticated
// signaling channel are independent requirements for keeping the microphone open.
internal class CallHealth(started: Long) {
    private var pollLoss: Long? = null
    private var mediaDeadline: Long? = started + 45_000
    private var restartAt: Long? = null
    private var attempts = 0
    private val disconnected get() = restartAt != null

    val reconnecting get() = disconnected || pollLoss != null
    val label get() = when {
        reconnecting -> "Reconnecting…"
        mediaDeadline != null -> "Connecting…"
        else -> "Connected"
    }

    fun poll(ok: Boolean, now: Long) {
        if (expired(now)) return
        pollLoss = if (ok) null else pollLoss ?: now
    }

    fun media(connected: Boolean, now: Long) {
        if (expired(now)) return
        if (connected) {
            restartAt = null
            attempts = 0
            mediaDeadline = null
        } else if (!disconnected) {
            restartAt = now + 5_000
            mediaDeadline = minOf(mediaDeadline ?: Long.MAX_VALUE, now + 30_000)
        }
    }

    // Called after applying all remote signaling. An outstanding offer leaves
    // WebRTC outside STABLE until the peer answers it.
    fun takeRestart(caller: Boolean, stable: Boolean, now: Long): Boolean {
        val due = restartAt ?: return false
        if (!caller || !stable || pollLoss != null || now < due || expired(now) || attempts >= 2) return false
        attempts++
        restartAt = now + 5_000
        return true
    }

    fun expired(now: Long) = mediaDeadline?.let { now >= it } == true ||
        pollLoss?.let { now - it >= 15_000 } == true
}

internal fun List<CallInfo>.incomingFor(uid: String) =
    singleOrNull { it.callee == uid && it.caller != uid && it.status == "ringing" }
