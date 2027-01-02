package app.bliss.mobile

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit

class NearRouteTest {
    private class Memory : SessionStore {
        var raw: String? = null
        override fun read() = raw
        override fun write(value: String) { raw = value }
        override fun clear() { raw = null }
    }
    private val chat = Chat("ab", "Maya", "", 0, 0, false, false, false)

    /** The server and the forwarder, each with what it was asked for. */
    private class Ways(val api: BlissApi, val disk: Memory, val server: HttpUrl, val forwarder: HttpUrl,
                       val direct: MutableList<RecordedRequest>, val near: MutableList<RecordedRequest>) {
        var answer: (RecordedRequest) -> MockResponse = { MockResponse().setBody("""{"ok":true}""") }
        var nearAnswer: (RecordedRequest) -> MockResponse = { answer(it).setHeader(NearRoute.MARK, "1") }
        fun useNear() {
            // The forwarder looks far quicker in these times.
            api.near.choose(forwarder) { if (it == forwarder) 50.0 else 500.0 }
            assertEquals(forwarder, api.near.using)
        }
        fun paths(list: List<RecordedRequest>) = list.map { it.path }
    }

    private fun ways(test: Ways.() -> Unit) {
        val identity = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(identity).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
        val loopback = java.net.InetAddress.getByName("127.0.0.1")
        MockWebServer().use { a -> MockWebServer().use { b ->
            val seen = listOf(a, b).map { Collections.synchronizedList(mutableListOf<RecordedRequest>()) }
            lateinit var ways: Ways
            listOf(a, b).forEachIndexed { i, server ->
                server.useHttps(tls.sslSocketFactory(), false)
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        seen[i] += request
                        return if (i == 0) ways.answer(request) else ways.nearAnswer(request)
                    }
                }
                server.start(loopback, 0)
            }
            val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .dns(object : okhttp3.Dns { override fun lookup(hostname: String) = listOf(loopback) }).build()
            val (main, other) = listOf(a, b).map { it.url("/").newBuilder().host("localhost").build() }
            val disk = Memory()
            val jar = SessionJar(main, disk)
            jar.saveFromResponse(main, listOfNotNull(Cookie.parse(main, "bliss_session=mine; Max-Age=3600; Path=/; Secure; HttpOnly")))
            ways = Ways(BlissApi(main, jar, client), disk, main, other, seen[0], seen[1])
            ways.test()
        } }
    }

    @Test fun quickRequestsTakeTheForwarderWithTheSession() = ways {
        useNear()
        api.health()
        assertEquals(listOf("/api/health"), paths(near))
        assertEquals("bliss_session=mine", near.single().getHeader("Cookie"))
        assertTrue(direct.isEmpty())
    }

    @Test fun signInAndEverythingElseNeverDo() = ways {
        useNear()
        answer = { MockResponse().setBody("""{"id":"1","name":"Maya"}""") }
        api.session()
        runCatching { api.authenticate(Page.Login, Form("a@example.test", "test-password", "", ""), "") }
        runCatching { api.security() }
        assertTrue(near.isEmpty())
        assertEquals(listOf("/api/auth/get-session", "/api/auth/login", "/api/security"), paths(direct))
    }

    @Test fun aRenewedSessionIsSavedForTheServerItself() = ways {
        useNear()
        answer = { MockResponse().setBody("""{"ok":true}""").addHeader("Set-Cookie", "bliss_session=next; Max-Age=3600; Path=/; Secure; HttpOnly") }
        api.health()
        assertTrue(disk.raw!!.startsWith("bliss_session=next"))
    }

    @Test fun whatTheForwarderRefusesGoesTheNormalWayOnce() = ways {
        useNear()
        answer = { MockResponse().setBody("{}") }
        // Its daily limit: an answer that isn't from Bliss.
        nearAnswer = { MockResponse().setResponseCode(429).setBody("limit") }
        api.deliver(listOf(chat.copy(pendingDelivery = "5")))
        assertEquals(1, near.size)
        assertEquals(1, direct.size)
        assertEquals(near.single().body.readUtf8(), direct.single().body.readUtf8())
        assertNull(api.near.using)
    }

    @Test fun blissSayingNoIsAnAnswerAndIsNotAskedTwice() = ways {
        useNear()
        answer = { MockResponse().setResponseCode(409).setBody("""{"code":"DEVICES_CHANGED"}""") }
        val failure = runCatching { api.deliver(listOf(chat.copy(pendingDelivery = "5"))) }.exceptionOrNull() as ApiFailure
        assertEquals("DEVICES_CHANGED", failure.reason)
        assertTrue(direct.isEmpty())
        assertEquals(forwarder, api.near.using)
    }

    @Test fun aBrokenForwarderIsLeftAtOnce() = ways {
        useNear()
        nearAnswer = { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
        api.health()
        assertEquals(1, direct.size)
        assertNull(api.near.using)
        assertFalse(Reach.down)
    }

    @Test fun somethingThatMayHaveArrivedIsNotSentAgain() = ways {
        useNear()
        nearAnswer = { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
        assertTrue(runCatching { api.deliver(listOf(chat.copy(pendingDelivery = "5"))) }.exceptionOrNull() is java.io.IOException)
        assertTrue(direct.isEmpty())
        assertNull(api.near.using)
    }

    @Test fun theServerNamesTheForwarderAndItIsMeasured() = ways {
        answer = {
            if (it.path == "/api/platform") MockResponse().setBody(JSONObject().put("near", forwarder.toString()).toString())
            else MockResponse().setBody("""{"ok":true}""").setBodyDelay(150, TimeUnit.MILLISECONDS)
        }
        nearAnswer = { MockResponse().setBody("""{"ok":true}""").setHeader(NearRoute.MARK, "1") }
        api.findNearest()
        assertEquals(forwarder, api.near.using)
        assertTrue("measured without the session", near.all { it.getHeader("Cookie") == null })
        // A server without one.
        answer = { MockResponse().setBody("{}") }
        api.findNearest()
        assertNull(api.near.using)
    }

    @Test fun aForwarderThatHoldsLiveEventsBackIsLeft() = ways {
        useNear()
        nearAnswer = { MockResponse().setHeader(NearRoute.MARK, "1").setHeader("Content-Type", "text/event-stream").setBody("") }
        runBlocking { api.changes().toList() }
        assertEquals("/api/events?v=2&ticks=1", near.single().path)
        assertNull(api.near.using)
        useNear()
        nearAnswer = { MockResponse().setHeader(NearRoute.MARK, "1").setBody("event: change\ndata: {}\n\n") }
        assertEquals(listOf<Live>(Live.Change), runBlocking { api.changes().toList() })
        assertEquals(forwarder, api.near.using)
    }

    @Test fun aCopyOfTheSessionSharesTheWayButNotTheCookies() = ways {
        useNear()
        val copy = api.snapshot()
        assertEquals(forwarder, copy.near.using)
        answer = { MockResponse().setBody("""{"ok":true}""").addHeader("Set-Cookie", "bliss_session=late; Max-Age=3600; Path=/; Secure; HttpOnly") }
        copy.health()
        assertEquals("bliss_session=mine", near.single().getHeader("Cookie"))
        assertTrue("the copy's answer stays out of the real session", disk.raw!!.startsWith("bliss_session=mine"))
        nearAnswer = { MockResponse().setResponseCode(429) }
        copy.health()
        assertNull("what the copy finds out counts for both", api.near.using)
    }

    @Test fun filesNeverTakeTheForwarder() = ways {
        useNear()
        answer = { MockResponse().setResponseCode(404).setBody("{}") }
        for (service in listOf(api, api.snapshot(), api.snapshot().snapshot())) runCatching { service.upload(chat, ByteArray(40)) }
        assertEquals(3, direct.size)
        assertTrue(near.isEmpty())
    }

    @Test fun somethingShortStillHasTimeForTheNormalWay() = ways {
        useNear()
        answer = { MockResponse().setBody("[]") }
        nearAnswer = { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }
        val start = System.nanoTime()
        assertTrue(api.ringing().isEmpty())
        assertTrue((System.nanoTime() - start) / 1e9 < 3)
        assertNull(api.near.using)
    }

    private class Shelf : RouteMemory.Store {
        val held = mutableMapOf<String, String>()
        override fun all() = held.toMap()
        override fun put(key: String, value: String) { held[key] = value }
        override fun remove(keys: Collection<String>) { held -= keys.toSet() }
    }

    @Test fun theQuickerWayIsRememberedPerNetwork() {
        val server = "https://chat.example.test/".toHttpUrl()
        val other = "https://near.example.test/".toHttpUrl()
        val shelf = Shelf()
        var network: String? = "mobile 1"
        var time = 1_000_000L
        fun memory(origin: HttpUrl = server) = RouteMemory(shelf, origin, { time }) { network }
        fun route(origin: HttpUrl = server) = NearRoute(origin, SessionJar(origin, Memory()), NearRoute.Way(memory(origin)).resume())
        fun NearRoute.measure(near: HttpUrl?, normal: Double, quick: Double?) = choose(near) { if (it == near) quick else normal }

        assertNull(route().using)
        route().measure(other, 500.0, 50.0)
        assertEquals("the next start takes it at once", other, route().using)
        assertTrue("networks are not kept by name", shelf.held.keys.none { "mobile" in it })
        assertNull("another server has its own", route("https://else.example.test/".toHttpUrl()).using)
        network = "wifi"; assertNull(route().using)
        network = null; assertNull(route().using)
        network = "mobile 1"; assertEquals(other, route().using)
        time += RouteMemory.KEEP; assertNull("a week later it has to show again", route().using)
        route().measure(other, 500.0, 50.0)
        // Slower here now, or not answering.
        route().measure(other, 50.0, 500.0); assertNull(route().using)
        route().measure(other, 500.0, 50.0)
        route().measure(other, 500.0, null); assertNull(route().using)
        // A different forwarder, then none at all.
        route().measure(other, 500.0, 50.0)
        network = "wifi"
        val newer = "https://newer.example.test/".toHttpUrl()
        route().measure(newer, 500.0, 50.0)
        network = "mobile 1"; assertNull(route().using)
        network = "wifi"; assertEquals(newer, route().using)
        network = "elsewhere"; route().measure(null, 500.0, 50.0)
        assertTrue(shelf.held.isEmpty())
        // The phone changed networks while it measured: that says nothing about the new one.
        route().choose(other) { network = "moved"; if (it == other) 50.0 else 500.0 }
        assertTrue(shelf.held.isEmpty())
    }

    @Test fun changingOverTakesAClearDifference() {
        fun rounds(vararg pairs: Pair<Double?, Double?>) = pairs.toList()
        fun all(normal: Double?, near: Double?) = List(7) { normal to near }
        assertTrue(NearRoute.pick(all(511.0, 236.0), false))
        assertFalse(NearRoute.pick(all(60.0, 59.0), false))
        assertFalse(NearRoute.pick(all(160.0, 130.0), false))
        // Once in use it stays until the normal way is clearly better.
        assertTrue(NearRoute.pick(all(130.0, 160.0), true))
        assertFalse(NearRoute.pick(all(100.0, 300.0), true))
        // Mostly quick, now and then slow: still the better one.
        assertTrue(NearRoute.pick(rounds(511.0 to 236.0, 500.0 to 240.0, 520.0 to 853.0, 505.0 to 230.0, 515.0 to 238.0, 692.0 to 236.0, 510.0 to 900.0), false))
        // Luck: a better middle, but it lost half of the rounds.
        assertFalse(NearRoute.pick(rounds(300.0 to 100.0, 300.0 to 100.0, 300.0 to 100.0, 300.0 to 100.0, 90.0 to 400.0, 90.0 to 400.0, 90.0 to 400.0), false))
        // Requests that got lost.
        assertFalse(NearRoute.pick(listOf(500.0 to null, 500.0 to null) + List(5) { 500.0 to 100.0 }, false))
        assertTrue(NearRoute.pick(all(null, 236.0), false))
    }

    @Test fun onlyAPlainHttpsAddressCounts() {
        assertNotNull(NearRoute.address("https://near.example"))
        for (bad in listOf("", "http://near.example", "https://near.example/x", "https://a@near.example", "near.example")) assertNull(NearRoute.address(bad))
    }
}
