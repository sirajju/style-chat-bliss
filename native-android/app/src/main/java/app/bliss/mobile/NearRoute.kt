package app.bliss.mobile

import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * A second way to the same server: a forwarder that some phone networks reach much sooner (forwarder/README.md).
 * It is used only while it's measurably faster here, only for what has to be quick, and never for sign-in. Whatever
 * it can't deliver takes the normal way at once. Sessions stay tied to the server's own address.
 */
internal class NearRoute(private val origin: HttpUrl, private val jar: SessionJar, val way: Way = Way()) : Interceptor {
    /** Which way is taken now. A session and its read-only copies share one. */
    class Way(private val memory: RouteMemory? = null) {
        @Volatile var using: HttpUrl? = null
        @Volatile var onUse: (() -> Unit)? = null
        /** Starts with what was faster on this network last time, or the normal way. */
        fun resume() = apply { using = memory?.recall() }
        fun network() = memory?.network()
        fun keep(near: HttpUrl, network: String?) { memory?.keep(near, network) }
        fun forget() { memory?.forget() }
        fun forgetAll() { memory?.forgetAll() }
    }

    /** The forwarder while it's in use, otherwise null. */
    val using get() = way.using
    /** Called when the forwarder comes into use, so the live connection can move to it. */
    var onUse by way::onUse

    fun leave() { way.using = null }

    fun suits(request: Request): Boolean {
        val path = request.url.encodedPathSegments
        return request.url.host == origin.host && request.url.port == origin.port && path.size > 1 && path[0] == "api" &&
            path[1] in QUICK && path.drop(2).all { it.matches(PLAIN) } && (request.body?.contentLength() ?: 0L) in 0..LARGEST_BODY
    }

    private fun HttpUrl.moved(host: HttpUrl) = newBuilder().scheme(host.scheme).host(host.host).port(host.port).build()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = using?.takeIf { suits(request) } ?: return chain.proceed(request)
        val live = request.url.encodedPath == "/api/events"
        // The jar knows the server's own address only, so the session is carried across here. A request that brought its
        // own cookie (the live connection) must not change the saved one.
        val brought = request.header("Cookie") != null
        val moved = request.newBuilder().url(request.url.moved(host)).apply {
            if (!brought) jar.loadForRequest(request.url).singleOrNull()?.let { header("Cookie", "${it.name}=${it.value}") }
        }.build()
        val started = System.nanoTime()
        // Something that is given only a few seconds must still have time left for the normal way.
        val limit = chain.call().timeout().timeoutNanos() / 1_000_000
        val quick = if (request.method == "GET" && !live && limit in 1..6000) (limit / 2).toInt() else Int.MAX_VALUE
        val answer = try {
            chain.withConnectTimeout(minOf(3000, quick), TimeUnit.MILLISECONDS)
                .let { if (live) it else it.withReadTimeout(minOf(8000, quick), TimeUnit.MILLISECONDS) }.proceed(moved)
        } catch (e: IOException) {
            val stopped = chain.call().isCanceled()
            // Someone leaving the screen says nothing about the route; a request that hung does.
            if (!stopped || System.nanoTime() - started > 3_000_000_000L) leave()
            // Only what surely never arrived, or does no harm twice, is sent again.
            if (stopped || !(request.method == "GET" || Reach.unreachable(e) || e is SSLException)) {
                if (using == null) way.forget()
                throw e
            }
            // Without any network both fail, and that says nothing about the forwarder.
            return chain.proceed(request).also { way.forget() }
        }
        if (answer.header(MARK) == null) {
            // Not from Bliss: the forwarder refused it, is gone, or has used up its day.
            leave()
            way.forget()
            if (request.method == "GET" || answer.code in 400..499) {
                answer.close()
                return chain.proceed(request)
            }
        } else if (!brought) Cookie.parseAll(request.url, answer.headers).takeIf { it.isNotEmpty() }?.let { jar.saveFromResponse(request.url, it) }
        return answer
    }

    /**
     * Times both ways in turn and keeps the better one. Changing over takes a clear difference, so a shaky signal
     * doesn't send the app back and forth. [time] gives milliseconds, or null when nothing came back.
     */
    fun choose(near: HttpUrl?, time: (HttpUrl) -> Double?) {
        if (near == null || near == origin) { way.forgetAll(); return leave() }
        val network = way.network()
        // The first request also opens the connection.
        time(origin)
        if (time(near) == null) { way.forget(); return leave() }
        val pairs = List(ROUNDS) { round ->
            if (round % 2 == 0) { val a = time(origin); a to time(near) } else { val b = time(near); time(origin) to b }
        }
        val next = pick(pairs, using != null)
        if (!next) { way.forget(); return leave() }
        val fresh = using == null
        way.using = near
        way.keep(near, network)
        if (fresh) onUse?.invoke()
    }

    companion object {
        const val MARK = "X-Bliss-Near"
        const val ROUNDS = 7
        private const val LARGEST_BODY = 512 * 1024L
        private val QUICK = setOf("health", "chats", "events", "receipts", "calls")
        private val PLAIN = Regex("[A-Za-z0-9_-]+")

        /** The address the server names, if it is a plain HTTPS one. */
        fun address(text: String): HttpUrl? = runCatching { serverOrigin(text) }.getOrNull()

        /** Whether to use the forwarder, from (normal, forwarder) times of each round. */
        fun pick(pairs: List<Pair<Double?, Double?>>, usingIt: Boolean): Boolean {
            val near = pairs.mapNotNull { it.second }
            val normal = pairs.mapNotNull { it.first }
            if (near.size < pairs.size - 1) return false
            if (normal.size < pairs.size / 2) return true
            fun clear(fast: List<Double>, slow: List<Double>, wins: Int): Boolean {
                val gain = middle(slow) - middle(fast)
                return gain >= 40 && gain >= middle(slow) * .25 && wins * 3 >= pairs.size * 2
            }
            return if (usingIt) !clear(normal, near, pairs.count { (a, b) -> a != null && (b == null || a < b) })
                else clear(near, normal, pairs.count { (a, b) -> b != null && (a == null || b < a) })
        }

        private fun middle(times: List<Double>) = times.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    }
}
