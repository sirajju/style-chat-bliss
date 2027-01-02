package app.bliss.mobile

import okhttp3.Cookie
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.flow.toList
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test

class BlissApiTest {
    private class Memory : SessionStore {
        var raw: String? = null
        override fun read() = raw
        override fun write(value: String) { raw = value }
        override fun clear() { raw = null }
    }

    private val cookie = "bliss_session=test-value; Max-Age=3600; Path=/; Secure; HttpOnly"
    private val form = Form("a@example.test", "test-password", "Alice", "")

    @Test fun strictOriginsAndCookies() {
        listOf("http://example.test", "https://u@example.test", "https://example.test/other",
            "https://example.test/?q=x", "https://example.test/#token", "example.test").forEach {
            assertTrue(runCatching { serverOrigin(it) }.isFailure)
        }
        val url = serverOrigin("https://example.test:8090")
        val disk = Memory()
        val jar = SessionJar(url, disk)
        for (bad in listOf(cookie.replace("Secure;", ""), cookie.replace("HttpOnly", ""),
            "$cookie; Domain=example.test", cookie.replace("Path=/", "Path=/api"),
            cookie.replace("3600", "0"))) {
            jar.saveFromResponse(url, listOfNotNull(Cookie.parse(url, bad)))
            assertNull(disk.raw)
        }
        jar.saveFromResponse(url, listOfNotNull(Cookie.parse(url, cookie)))
        assertEquals("test-value", SessionJar(url, disk).loadForRequest(url).single().value)
        for (other in listOf("https://example.test", "https://other.test:8090")) {
            assertTrue(jar.loadForRequest(serverOrigin(other)).isEmpty())
        }
        jar.clear()
        assertNull(disk.raw)
    }

    private fun withServer(test: (MockWebServer, BlissApi, Memory) -> Unit) {
        val identity = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(identity).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(tls.sslSocketFactory(), false)
            // A broken connection can make OkHttp try a different localhost address.
            // Resolve the fixture only to the interface on which it listens.
            val loopback = java.net.InetAddress.getByName("127.0.0.1")
            server.start(loopback, 0)
            val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String) = listOf(loopback)
                }).build()
            val url = server.url("/").newBuilder().host("localhost").build()
            val disk = Memory()
            test(server, BlissApi(url, SessionJar(url, disk), client), disk)
        }
    }

    @Test fun unreachableServerCountsAsOffline() = withServer { server, api, _ ->
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        api.health()
        assertFalse(Reach.down)
        // A tunnel in front answers 530/502 while Bliss itself is down.
        server.enqueue(MockResponse().setResponseCode(530))
        runCatching { api.health() }
        assertTrue(Reach.down)
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        api.health()
        assertFalse(Reach.down)
        // The server itself is gone: connection refused.
        server.shutdown()
        assertTrue(runCatching { api.health() }.isFailure)
        assertTrue(Reach.down)
        Reach.answered()
    }

    @Test fun groupAdminRequestsAndReportTime() = withServer { server, api, _ ->
        val group = Chat("group-abc", "Friends", "", 0, 0, false, false, false, group = true)
        server.enqueue(MockResponse().setBody("""{"id":"group-abc"}"""))
        api.group(group, "promote", "", emptyList(), "member-1")
        val promotion = server.takeRequest()
        assertEquals("PATCH", promotion.method)
        assertEquals("/api/groups/group-abc", promotion.path)
        val body = org.json.JSONObject(promotion.body.readUtf8())
        assertEquals("promote", body.getString("action"))
        assertEquals("member-1", body.getString("target"))
        server.enqueue(MockResponse().setBody("""[{"id":"0123456789abcdef","author":"Ada","reason":"Spam","text":"Example","created":1700000000}]"""))
        val report = api.reports(group).single()
        assertEquals(1700000000L, report.created)
        assertEquals("/api/groups/group-abc/reports", server.takeRequest().path)
        for (remove in listOf(false, true)) {
            server.enqueue(MockResponse().setBody("{}"))
            api.moderate(group, report.id, remove)
            val request = server.takeRequest()
            assertEquals("/api/groups/group-abc/reports/0123456789abcdef", request.path)
            assertEquals("POST", request.method)
            assertEquals(if (remove) "remove" else "dismiss", org.json.JSONObject(request.body.readUtf8()).getString("action"))
        }
    }

    @Test fun searchSnapshotUsesOnlyAuthenticatedHistoryAndDirectoryReads() = withServer { server, api, _ ->
        server.enqueue(MockResponse().addHeader("Set-Cookie", cookie).setBody("""{"code":"LOGIN_SUCCESS"}"""))
        api.authenticate(Page.Login, form, "")
        server.takeRequest()
        val ticket = TransferTicket()
        val reader = api.snapshot(ticket)
        val chat = Chat("ab", "Bob", "", 1, 0, false, false, false)
        val query = MessageQuery("private words", SearchSender.All, 0, false)
        server.enqueue(MockResponse().setBody("""{"members":[{"userId":"a","me":true},{"userId":"b","me":false}],"devices":[]}"""))
        server.enqueue(MockResponse().setBody("""[{"id":"2","text":"private words","timestamp":1}]"""))
        val directory = reader.directory("a", chat)
        val rows = reader.history(chat, "3") { directory.decrypt(it, null, null) }
        assertEquals("2", SearchScan.start(query, listOf(chat)).advance(chat, rows, 10).hits.single().id)
        for (path in listOf("/api/chats/ab/devices", "/api/chats/ab/messages?before=3")) {
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals(path, request.path)
            assertEquals(0L, request.bodySize)
            assertNotNull(request.getHeader("Cookie"))
            assertFalse(request.headers.toString().contains("private words"))
        }
        ticket.cancel()
        assertThrows(TransferStopped::class.java) { reader.history(chat) }
        assertEquals(3, server.requestCount)
        assertTrue(api.hasSession())
    }

    @Test fun signInRestoreAndLogout() = withServer { server, api, disk ->
        server.enqueue(MockResponse().addHeader("Set-Cookie", cookie).setBody("""{"code":"LOGIN_SUCCESS"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"1","name":"Alice"}"""))
        server.enqueue(MockResponse().setBody("""[{"id":"ab","name":"Bob","lastE2ee":{},"lastMessage":"hidden"}]"""))
        server.enqueue(MockResponse().setBody("""[{"id":"3","timestamp":1,"e2ee":{},"text":"hidden"}]"""))
        server.enqueue(MockResponse().setBody("""{"code":"LOGOUT_SUCCESS"}"""))
        api.authenticate(Page.Login, form, "")
        assertNotNull(disk.raw)
        assertEquals("Alice", api.session().name)
        val chat = api.chats().single()
        assertEquals("Encrypted message", chat.preview)
        assertFalse(api.history(chat).single().text.contains("hidden"))
        api.logout()
        assertFalse(api.hasSession())
        assertNull(disk.raw)
        for (path in listOf("auth/login", "auth/get-session", "chats", "chats/ab/messages", "auth/logout")) {
            val request = server.takeRequest()
            assertEquals("/api/$path", request.path)
            if (path != "auth/login") assertEquals("bliss_session=test-value", request.getHeader("Cookie"))
        }
    }

    @Test fun challengeResetAndRevocation() = withServer { server, api, disk ->
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"challenge":"test-id"}"""))
        server.enqueue(MockResponse().setBody("true"))
        val challenge = api.authenticate(Page.Forgot, form, "")
        assertEquals("test-id", challenge)
        api.authenticate(Page.Reset, form.copy(code = "123456"), challenge!!)
        assertFalse(server.takeRequest().body.readUtf8().contains("password"))
        assertTrue(server.takeRequest().body.readUtf8().contains("test-id"))
        server.enqueue(MockResponse().addHeader("Set-Cookie", cookie).setResponseCode(201).setBody("{}"))
        api.authenticate(Page.Register, form, "")
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertThrows(ApiFailure::class.java) { api.session() }
        assertNull(disk.raw)
        assertFalse(api.hasSession())
    }

    @Test fun registrationChallengeAndOfflineLogout() = withServer { server, api, disk ->
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"challenge":"registration"}"""))
        val signup = form.copy(name = "Ada", surname = "Lovelace")
        val challenge = api.authenticate(Page.Register, signup, "")
        assertEquals("registration", challenge)
        assertFalse(api.hasSession())
        server.enqueue(MockResponse().addHeader("Set-Cookie", cookie).setResponseCode(201).setBody("{}"))
        api.authenticate(Page.Verify, signup.copy(code = "123456"), challenge!!)
        val initial = org.json.JSONObject(server.takeRequest().body.readUtf8())
        val verify = org.json.JSONObject(server.takeRequest().body.readUtf8())
        for (request in listOf(initial, verify)) {
            assertEquals("Ada", request.getString("firstName"))
            assertEquals("Lovelace", request.getString("lastName"))
        }
        assertEquals("123456", verify.getString("code"))
        assertEquals("registration", verify.getString("challenge"))
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(ApiFailure::class.java) { api.logout() }
        assertNull(disk.raw)
        assertFalse(api.hasSession())
    }

    @Test fun refuseRedirects() = withServer { server, api, _ ->
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/other")))
        assertThrows(ApiFailure::class.java) { api.authenticate(Page.Login, form, "") }
        assertEquals(1, server.requestCount)
    }

    private val attachmentChat = Chat("ab","Bob","",0,0,false,false,false)
    private val etag = "\"" + "a".repeat(32) + "\""

    // MockWebServer's chunk framing is HTTP/1.1 only.
    private fun MockWebServer.interruptAttachment(cipher: ByteArray) {
        protocols = listOf(okhttp3.Protocol.HTTP_1_1)
        enqueue(MockResponse().addHeader("ETag", etag)
            .setChunkedBody(okio.Buffer().write(cipher, 0, 10), 5))
    }

    @Test fun interruptedAttachmentResumesAtExactOffset() = withServer { server, api, _ ->
        val plain = ByteArray(100000) { it.toByte() }
        val (file, cipher) = MediaInfo.seal("doc","application/octet-stream",plain)
        server.interruptAttachment(cipher)
        server.enqueue(MockResponse().setResponseCode(206).addHeader("ETag", etag)
            .addHeader("Content-Range", "bytes 10-${cipher.lastIndex}/${cipher.size}")
            .setBody(okio.Buffer().write(cipher, 10, cipher.size - 10)))
        val labels = mutableListOf<String>()
        api.progress = { label, _ -> labels.add(label) }
        assertArrayEquals(plain, api.download(attachmentChat, "1", file))
        assertNull(server.takeRequest().getHeader("Range"))
        val resume = server.takeRequest()
        assertEquals("bytes=10-", resume.getHeader("Range"))
        assertEquals(etag, resume.getHeader("If-Range"))
        assertEquals("identity", resume.getHeader("Accept-Encoding"))
        assertTrue("Resuming" in labels)
        assertEquals("", labels.last())
    }

    @Test fun brokenSocketResumesKnownLengthAttachment() = withServer { server, api, _ ->
        server.protocols = listOf(okhttp3.Protocol.HTTP_1_1)
        val plain = ByteArray(16368) { it.toByte() }
        val (file, cipher) = MediaInfo.seal("doc", "application/octet-stream", plain)
        val half = cipher.size / 2
        server.enqueue(MockResponse().addHeader("ETag", etag).setBody(okio.Buffer().write(cipher))
            .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        server.enqueue(MockResponse().setResponseCode(206).addHeader("ETag", etag)
            .addHeader("Content-Range", "bytes $half-${cipher.lastIndex}/${cipher.size}")
            .setBody(okio.Buffer().write(cipher, half, cipher.size - half)))
        assertArrayEquals(plain, api.download(attachmentChat, "5", file))
        server.takeRequest()
        assertEquals("bytes=$half-", server.takeRequest().getHeader("Range"))
    }

    @Test fun fullFallbackReplacesPartialBytesAndVerifiesContent() = withServer { server, api, _ ->
        val plain = "test data".toByteArray()
        val (file, cipher) = MediaInfo.seal("doc","text/plain",plain)
        server.interruptAttachment(ByteArray(10))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(cipher)))
        assertArrayEquals(plain, api.download(attachmentChat, "2", file))
        server.interruptAttachment(cipher)
        server.enqueue(MockResponse().setBody(okio.Buffer().write(ByteArray(cipher.size))))
        assertThrows(MessagingError::class.java) { api.download(attachmentChat, "3", file) }
        assertEquals(4, server.requestCount)
    }

    @Test fun invalidOrRevokedRangeStopsWithoutAnotherRetry() = withServer { server, api, _ ->
        val (file, cipher) = MediaInfo.seal("doc","text/plain","data".toByteArray())
        val suffix = cipher.copyOfRange(10, cipher.size)
        for ((offset, tag) in listOf(9 to etag, 10 to "\"different\"")) {
            server.interruptAttachment(cipher)
            server.enqueue(MockResponse().setResponseCode(206).addHeader("ETag", tag)
                .addHeader("Content-Range", "bytes $offset-${cipher.lastIndex}/${cipher.size}")
                .setBody(okio.Buffer().write(suffix)))
            assertThrows(java.io.IOException::class.java) { api.download(attachmentChat, "4", file) }
        }
        server.interruptAttachment(cipher)
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(404, assertThrows(ApiFailure::class.java) { api.download(attachmentChat, "4", file) }.status)
        assertEquals(6, server.requestCount)
    }

    @Test fun cancelDuringDownloadSuppressesAutomaticResume() = withServer { server, api, _ ->
        val control = TransferControl()
        api.control = control
        val (file, bytes) = MediaInfo.seal("doc","text/plain",ByteArray(16384))
        server.interruptAttachment(bytes)
        server.enqueue(MockResponse().setResponseCode(500))
        api.progress = { label, _ -> if (label == "Downloading") control.active.value?.cancel() }
        assertThrows(TransferStopped::class.java) { api.download(attachmentChat, "7", file) }
        assertEquals(1, server.requestCount)
        assertNull(control.active.value)
    }

    @Test fun cancelDuringUploadReleasesControlForExplicitRetry() = withServer { server, api, _ ->
        val control = TransferControl()
        api.control = control
        val bytes = ByteArray(512 * 1024)
        val id = "a".repeat(32)
        repeat(2) { server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"$id"}""")) }
        api.progress = { label, _ -> if (label == "Uploading") control.active.value?.cancel() }
        assertThrows(TransferStopped::class.java) { api.upload(attachmentChat, bytes) }
        assertNull(control.active.value)
        api.progress = null
        assertEquals(id, api.upload(attachmentChat, bytes))
        assertNull(control.active.value)
    }

    @Test fun voiceUploadRunsBesideTheMainTransfer() = withServer { server, api, _ ->
        val chat = Chat("ab", "Bob", "", 0, 0, false, false, false)
        val bytes = ByteArray(64)
        val control = TransferControl()
        api.control = control
        val seen = mutableListOf<String>()
        api.progress = { label, _ -> seen.add(label) }
        val id = "b".repeat(32)
        // A photo holds the only transfer slot: a voice note with its own ticket still goes out, and leaves it alone.
        control.run { photo ->
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"$id"}"""))
            assertEquals(id, api.upload(chat, bytes, TransferTicket()))
            assertThrows(MessagingError::class.java) { api.upload(chat, bytes) }
            assertSame(photo, control.active.value)
            assertFalse(photo.cancelled)
        }
        assertTrue(seen.isEmpty())
        // Stopped before it starts: nothing is sent.
        val stopped = TransferTicket().apply { cancel() }
        val before = server.requestCount
        assertThrows(TransferStopped::class.java) { api.upload(chat, bytes, stopped) }
        assertEquals(before, server.requestCount)
        // Once the upload is finished the message itself is going out: too late to cancel.
        val done = TransferTicket()
        assertTrue(done.finish())
        done.cancel()
        assertFalse(done.cancelled)
    }

    @Test fun mediaRoutesCursorAndReceipt() = withServer { server, api, _ ->
        val chat = Chat("ab","Bob","",0,0,false,false,false)
        val plain = "secret bytes".toByteArray()
        val (info, cipher) = MediaInfo.seal("secret.txt","text/plain",plain)
        val blob = "a".repeat(32)
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"$blob"}"""))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(cipher)))
        server.enqueue(MockResponse().setBody("[]"))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val progress = mutableListOf<Pair<String, Int>>()
        api.progress = { label, percent -> progress.add(label to percent) }
        assertEquals(blob,api.upload(chat,cipher))
        val upload = server.takeRequest()
        assertEquals("/api/chats/ab/blobs",upload.path)
        assertArrayEquals(cipher,upload.body.readByteArray())
        assertArrayEquals(plain,api.download(chat,"9",info))
        assertEquals(listOf("Uploading" to 100, "" to 0, "Downloading" to 100, "" to 0), progress)
        assertEquals("/api/chats/ab/messages/9/media",server.takeRequest().path)
        assertTrue(api.history(chat,"9").isEmpty())
        assertEquals("/api/chats/ab/messages?before=9",server.takeRequest().path)
        api.receipt(chat,"9")
        val read = server.takeRequest()
        assertEquals("PUT",read.method)
        assertEquals("/api/chats/ab/receipt",read.path)
        val payload = org.json.JSONObject(read.body.readUtf8())
        assertTrue(payload.getBoolean("read"))
        assertEquals("9",payload.getString("messageId"))
    }

    @Test fun profilePreservesOrRemovesPhotoAndNeverWritesEmail() = withServer { server, api, _ ->
        val body = """{"name":"Ada","email":"ada@example.test","avatar":"","about":"bio","phone":"","location":"home"}"""
        repeat(3) { server.enqueue(MockResponse().setBody(body)) }
        val profile = api.profile()
        assertEquals("/api/profile", server.takeRequest().path)
        api.profile(profile.copy(name = " Ada "))
        val update = server.takeRequest()
        assertEquals("PUT", update.method)
        val fields = org.json.JSONObject(update.body.readUtf8())
        assertEquals("Ada", fields.getString("name"))
        assertFalse(fields.has("photo"))
        assertFalse(fields.has("email"))
        api.profile(profile.copy(photo = byteArrayOf()))
        assertEquals("", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("photo"))
        assertThrows(MessagingError::class.java) { profile.copy(name = "😀".repeat(31)).body() }
        assertThrows(IllegalArgumentException::class.java) { api.avatar("https://example.test/profile/photos/x") }
    }

    @Test fun selectedDeletesAndSnapshotClear() = withServer { server, api, _ ->
        val chat = Chat("abc","A","",0,0,false,false,false)
        repeat(2) { server.enqueue(MockResponse().setBody("""{"ok":true}""")) }
        api.delete(chat, listOf("1", "2"), "me")
        val req = server.takeRequest()
        assertEquals("/api/chats/abc/delete-messages", req.path)
        val selected = org.json.JSONObject(req.body.readUtf8())
        assertEquals("me", selected.getString("scope"))
        assertEquals(2, selected.getJSONArray("ids").length())
        api.delete(chat, listOf("8"), "clear")
        val clear = org.json.JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("8", clear.getString("through"))
        assertFalse(clear.has("ids"))
        assertThrows(IllegalArgumentException::class.java) { api.delete(chat, emptyList(), "everyone") }
        assertThrows(IllegalArgumentException::class.java) { api.delete(chat, listOf("1","2"), "clear") }
    }

    @Test fun starsSearchAndUnlink() = withServer { server, api, _ ->
        val chat = Chat("abc","A","",0,0,false,false,false)
        val row = historyFrom("""[{"id":"42","timestamp":1,"bookmarked":true,"text":"Hello Android"}]""").single()
        assertTrue(row.starred)
        assertTrue(row.matchesSearch("  ANDroid "))
        assertFalse(row.copy(readable = false).matchesSearch("Hello"))
        assertFalse(row.copy(deleted = true).matchesSearch("Hello"))
        repeat(3) { server.enqueue(MockResponse().setBody("""{"ok":true}""")) }
        api.star(chat, row.id, false)
        val star = server.takeRequest()
        assertEquals("/api/chats/abc/messages/42/flags", star.path)
        assertFalse(org.json.JSONObject(star.body.readUtf8()).getBoolean("bookmarked"))
        api.preference("photoVisibility", false)
        assertEquals("nobody", org.json.JSONObject(server.takeRequest().body.readUtf8()).getString("photoVisibility"))
        api.revoke("a".repeat(24))
        assertEquals("DELETE", server.takeRequest().method)
        assertThrows(IllegalArgumentException::class.java) { api.revoke("../profile") }
    }

    @Test fun alertRequiresBindingExpiryAndKnownKind() {
        val data = mapOf("binding" to "current", "kind" to "call", "expires" to "100")
        assertTrue(validAlert(data, "current", 99))
        assertFalse(validAlert(data, "current", 100))
        assertFalse(validAlert(data, "old", 99))
        assertFalse(validAlert(data, null, 99))
        assertFalse(validAlert(data + ("kind" to "other"), "current", 99))
    }

    @Test fun incomingAlertChecksSessionAndRingingStateWithoutAnswering() = withServer { server, api, _ ->
        val id = "a".repeat(64)
        for (state in listOf("ringing", "ended")) {
            server.enqueue(MockResponse().setBody("""{"id":"2","name":"Bob"}"""))
            server.enqueue(MockResponse().setBody("""[{"id":"$id","mode":"audio","caller":"1","callee":"2","callerName":"A","calleeName":"B","status":"$state"}]"""))
            assertEquals(if (state == "ringing") id else null, api.incomingAlert()?.id)
            assertEquals("/api/auth/get-session", server.takeRequest().path)
            val poll = server.takeRequest()
            assertEquals("GET", poll.method)
            assertEquals("/api/calls", poll.path)
        }
        assertEquals(4, server.requestCount)
    }

    @Test fun callRoutesRejectGroupsAndUseSignalData() = withServer { server, api, _ ->
        val chat = Chat("abc","A","",0,0,false,false,false)
        val id = "a".repeat(64)
        val json = """{"id":"$id","mode":"video","caller":"1","callee":"2","callerName":"A","calleeName":"B","status":"ringing"}"""
        repeat(2) { server.enqueue(MockResponse().setBody(json)) }
        assertThrows(IllegalArgumentException::class.java) { api.dial(chat.copy(group = true), true) }
        assertThrows(IllegalArgumentException::class.java) { api.dial(chat.copy(self = true), false) }
        val call = api.dial(chat, true)
        assertTrue(call.video)
        assertEquals("/api/chats/abc/calls", server.takeRequest().path)
        api.signal(call, "ice", org.json.JSONObject().put("candidate","example"))
        val req = server.takeRequest()
        assertEquals("/api/calls/$id/signals", req.path)
        assertEquals("example", org.json.JSONObject(req.body.readUtf8()).getJSONObject("data").getString("candidate"))
    }

    @Test fun messageControlsUseSeparatePayloads() = withServer { server, api, _ ->
        val chat = Chat("c", "Chat", "", 0, 0, false, false, false)
        repeat(5) { server.enqueue(MockResponse().setBody("{}")) }
        api.edit(chat, "5", org.json.JSONObject().put("cipher", "sealed"))
        server.takeRequest().apply {
            assertEquals("PATCH", method)
            assertEquals("/api/chats/c/messages/5", path)
            assertEquals("""{"e2ee":{"cipher":"sealed"}}""", body.readUtf8())
        }
        api.pin(chat, "5", true)
        server.takeRequest().apply {
            assertEquals("PUT", method)
            assertEquals("/api/chats/c/messages/5/flags", path)
            assertEquals("""{"pinned":true}""", body.readUtf8())
        }
        api.report(chat, "5", "Spam", "approved text")
        server.takeRequest().apply {
            assertEquals("/api/chats/c/messages/5/report", path)
            assertEquals("approved text", org.json.JSONObject(body.readUtf8()).getString("text"))
        }
        api.block(chat, true)
        api.block(chat, false)
        assertEquals("POST", server.takeRequest().method)
        assertEquals("DELETE", server.takeRequest().method)
        assertThrows(IllegalArgumentException::class.java) { api.block(chat.copy(self = true), true) }
    }

    @Test fun editAndReportEligibility() {
        val row = historyFrom("""[{"id":"1","timestamp":1,"isOwn":true,"edited":true,"pinned":true,"e2ee":{}}]""") {
            Content("changed")
        }.single()
        assertTrue(row.pinned && row.edited && row.editable && !row.reportable)
        assertFalse(row.copy(encrypted = false).editable)
        assertFalse(row.copy(system = true).editable)
        assertFalse(row.copy(deleted = true).editable)
        assertTrue(row.copy(own = false).reportable)
        assertFalse(row.copy(own = false, readable = false).reportable)
        assertFalse(validEdit("é".repeat(8001)))
        assertTrue(validEdit("é".repeat(8000)))
        val photo = MediaInfo.seal("photo.jpg", "image/jpeg", byteArrayOf(1), once = true).first
        assertNull(row.copy(media = photo).category)
        assertFalse(row.copy(media = photo).editable)
        assertFalse(row.copy(own = false, once = photo).reportable)
    }

    @Test fun cancellationKeepsConcurrencyTokens() = withServer { server, api, _ ->
        val chat = Chat("ab", "Bob", "", 0, 0, false, false, false)
        val id = java.util.UUID.randomUUID().toString()
        repeat(2) { server.enqueue(MockResponse().setBody("{}")) }
        api.remind(Reminder("ab", "42", 7000), 0)
        server.takeRequest().apply {
            assertEquals("DELETE", method)
            assertEquals("/api/chats/ab/messages/42/reminder", path)
            assertEquals(7000L, org.json.JSONObject(body.readUtf8()).getLong("previousDue"))
        }
        api.schedule(chat, id, 0, 3, null)
        server.takeRequest().apply {
            assertEquals("DELETE", method)
            assertEquals("/api/chats/ab/scheduled/$id", path)
            assertEquals(3L, org.json.JSONObject(body.readUtf8()).getLong("revision"))
        }
    }

    @Test fun ambiguousSubmissionRequiresReceiptBeforeResend() = withServer { server, api, _ ->
        val row = PendingText("op", "ab", "fp", org.json.JSONObject(), null, "Sending")
        server.enqueue(MockResponse().setBody("""{"state":"sent"}"""))
        assertEquals("sent", row.confirmOutcome(api, "a"))
        assertEquals("GET", server.takeRequest().method)
        for (code in listOf(503, 404)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("""{"code":"OUTBOX_NOT_FOUND"}"""))
            if (code == 404) assertNull(row.confirmOutcome(api, "a"))
            else assertThrows(ApiFailure::class.java) { row.confirmOutcome(api, "a") }
            assertEquals("GET", server.takeRequest().method)
        }
        server.enqueue(MockResponse().setBody("""{"state":"cancelled"}"""))
        assertEquals("cancelled", row.marked("Cancelling").confirmOutcome(api, "a"))
        assertEquals("DELETE", server.takeRequest().method)
        assertEquals(4, server.requestCount)
    }

    @Test fun retryPreservesOperationAndCiphertext() = withServer { server, api, _ ->
        val id = java.util.UUID.randomUUID().toString()
        val original = PendingText(id, "ab", "approved", org.json.JSONObject().put("ct", "ciphertext"), "7")
        val stored = org.json.JSONArray().put(original.marked("Sending").json()).toString()
        val restored = decodeQueue(stored).single()
        assertEquals("Sending", restored.status)
        listOf(original, restored).forEach { item ->
            server.enqueue(MockResponse().setBody("""{"state":"sent"}"""))
            assertEquals("sent", api.submit("a", item, "POST"))
            server.takeRequest().apply {
                assertEquals("/api/outbox/a/ab/$id", path)
                val payload = org.json.JSONObject(body.readUtf8())
                assertEquals("ciphertext", payload.getJSONObject("e2ee").getString("ct"))
                assertEquals("7", payload.getString("replyId"))
                assertFalse(payload.has("text"))
            }
        }
    }

    @Test fun queueKeepsChatOrderAndPrioritizesCancellation() {
        fun pending(id: String, chat: String) = PendingText(id, chat, "fp", org.json.JSONObject(), null)
        val held = pending("1", "ab").marked("Needs review")
        val next = pending("2", "ab")
        val other = pending("3", "ac")
        assertNull(listOf(held, next).nextDelivery())
        assertSame(other, listOf(held, next, other).nextDelivery())
        val cancel = next.marked("Cancelling")
        assertSame(cancel, listOf(other, held, cancel).nextDelivery())
    }

    @Test fun deliveryCapabilitiesAndTimerOptions() = withServer { server, api, _ ->
        server.enqueue(MockResponse().setBody("""{"enabled":true,"version":2}"""))
        server.enqueue(MockResponse().setBody("""{"enabled":true}"""))
        assertFalse(api.capability("outbox"))
        assertTrue(api.capability("scheduled"))
        val chat = chatsFrom("""[{"id":"ab","name":"Other","disappearing":86400,"encrypted":true}]""").single()
        assertTrue(chat.encrypted)
        assertEquals("24 hours", timers[chat.timer])
        assertThrows(IllegalArgumentException::class.java) { api.timer(chat, 42) }
    }

    @Test fun chatSettingsPreserveServerSideEffects() = withServer { server, api, _ ->
        val chat = Chat("ab", "Bob", "", 0, 0, true, false, false)
        server.enqueue(MockResponse().setBody("""{"archived":true,"pinned":false,"markedUnread":true,"mutedUntil":-1}"""))
        val result = api.chatPreference(chat, "archived", true)
        server.takeRequest().apply {
            assertEquals("/api/chats/ab/prefs", path)
            assertEquals("PUT", method)
            assertEquals("""{"archived":true}""", body.readUtf8())
        }
        assertTrue(result.archived && result.marked && result.muted(1000L))
        assertFalse(result.pinned)
        assertFalse(result.copy(mutedUntil = 1000).muted(1000))
        assertTrue(result.copy(mutedUntil = 1001).muted(1000))
        assertThrows(IllegalArgumentException::class.java) { api.chatPreference(chat, "mute", -2L) }
        assertThrows(IllegalArgumentException::class.java) { api.chatPreference(chat, "pinned", "yes") }
    }

    @Test fun presenceAndTypingAreScopedToDirectChats() = withServer { server, api, _ ->
        val chat = Chat("ab", "Bob", "", 0, 0, false, false, false)
        server.enqueue(MockResponse().setBody("""{"connected":null}"""))
        server.enqueue(MockResponse().setBody("""{"typing":true}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setBody("""{"typing":true,"activity":"recording"}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        assertNull(api.connected(chat))
        // Older servers answer without "activity": that means typing.
        assertEquals("typing", api.typing(chat))
        api.setTyping(chat, false)
        assertEquals("recording", api.typing(chat))
        api.setTyping(chat, true, recording = true)
        assertEquals("/api/chats/ab/presence", server.takeRequest().path)
        assertEquals("/api/chats/ab/typing", server.takeRequest().path)
        server.takeRequest().apply {
            assertEquals("PUT", method)
            assertEquals("/api/chats/ab/typing", path)
            assertEquals("""{"typing":false}""", body.readUtf8())
        }
        server.takeRequest()
        server.takeRequest().apply {
            val sent = org.json.JSONObject(body.readUtf8())
            assertTrue(sent.getBoolean("typing"))
            assertEquals("recording", sent.getString("activity"))
        }
        for (other in listOf(chat.copy(self = true), chat.copy(group = true), chat.copy(blocked = true))) {
            assertThrows(IllegalArgumentException::class.java) { api.setTyping(other, true) }
            assertThrows(IllegalArgumentException::class.java) { api.connected(other) }
        }
    }

    @Test fun typingRequiresRecentEdits() {
        assertFalse(typingActive(0, 1))
        assertTrue(typingActive(2, 3001))
        assertFalse(typingActive(2, 3002))
        assertFalse(typingActive(3, 2))
    }

    @Test fun zoomPanningStopsAtImageEdges() {
        assertEquals(0f, boundPan(400f, 80f, 200f, 2f), 0.01f)
        assertEquals(100f, boundPan(400f, 200f, 200f, 2f), 0.01f)
        assertEquals(-100f, boundPan(-400f, 200f, 200f, 2f), 0.01f)
        assertEquals(42f, boundPan(42f, 200f, 200f, 2f), 0.01f)
    }

    @Test fun groupProfileRespectsPrivacyAndEncodesMember() = withServer { server, api, _ ->
        val chat = Chat("ab","Team","",0,0,true,false,false).copy(group = true, self = false)
        server.enqueue(MockResponse().setBody("""{"id":"b+1","name":"Bob","infoHidden":true,"email":"private","about":"private"}"""))
        val contact = api.contact(chat, "b+1")
        assertEquals("b+1", server.takeRequest().requestUrl?.queryParameter("user"))
        assertTrue(contact.hidden && contact.email.isEmpty() && contact.about.isEmpty())
        val blocked = contactFrom(org.json.JSONObject("""{"id":"b","name":"B","blocked":true,"avatar":"hidden","phone":"123"}"""))
        assertTrue(blocked.avatar.isEmpty() && blocked.phone.isEmpty())
    }

    @Test fun receiptTimesRequireVisibleStatusAndOwnedMessage() = withServer { server, api, _ ->
        val chat = Chat("ab","Bob","",0,0,false,false,false)
        val entry = Entry("12","hello",true,1,false)
        server.enqueue(MockResponse().setBody("""{"sentAt":1,"recipients":[{"name":"Bob","read":false,"delivered":false,"readAt":5,"deliveredAt":3}]}"""))
        val receipt = api.messageInfo(chat, entry).recipients.single()
        assertNull(receipt.readAt)
        assertNull(receipt.deliveredAt)
        assertTrue(server.takeRequest().path!!.endsWith("/chats/ab/messages/12/info"))
        for (invalid in listOf(entry.copy(own=false),entry.copy(system=true),entry.copy(deleted=true)))
            assertThrows(IllegalArgumentException::class.java) { api.messageInfo(chat, invalid) }
        assertEquals(1, server.requestCount)
    }

    @Test fun forwardingPreservesOrderAndRejectsWholeInvalidSelection() {
        val one = Entry("1","one",true,1,false)
        val two = one.copy(id="2",text="two")
        val ids = linkedSetOf("2","1")
        assertEquals(listOf(one,two),forwardRows(listOf(one,two),ids))
        val once = MediaInfo.seal("photo.jpg","image/jpeg",byteArrayOf(1),once=true).first
        for (invalid in listOf(two.copy(id="3"),two.copy(expires=5),two.copy(system=true),
            two.copy(readable=false),two.copy(deleted=true),two.copy(once=once),two.copy(media=once)))
            assertThrows(MessagingError::class.java) { forwardRows(listOf(one,invalid),ids) }
    }

    @Test fun gallerySkipsUnavailableFilesAndIgnoresDiagonalDrags() {
        val photo = MediaInfo.seal("photo.jpg","image/jpeg",byteArrayOf(1)).first
        val item = Entry("1","",true,1,false,media=photo)
        assertEquals(listOf(item),galleryItems(listOf(item,item.copy(expires=10),item.copy(deleted=true),
            item.copy(once=photo),item.copy(media=null),item.copy(readable=false)),10))
        assertEquals(0,swipeStep(90f,80f,72f))
        assertEquals(0,swipeStep(60f,0f,72f))
        assertEquals(1,swipeStep(-80f,0f,72f))
        assertEquals(-1,swipeStep(80f,0f,72f))
        // Only a clear pull down closes the viewer.
        assertTrue(pulledAway(20f,130f,110f))
        assertFalse(pulledAway(0f,90f,110f))
        assertFalse(pulledAway(120f,130f,110f))
        assertFalse(pulledAway(0f,-300f,110f))
    }

    @Test fun forwardTargetsExcludeSourceAndBlockedChats() {
        val group = Chat("group-a","Team","",0,0,false,false,false,group=true)
        val direct = group.copy(id="ab",group=false)
        assertTrue(group.canReceiveForward(group))
        assertFalse(direct.copy(blocked=true).canReceiveForward(group))
        assertTrue(group.canReceiveForward(direct))
        assertTrue(group.copy(id="group-b").canReceiveForward(group))
        assertTrue(direct.copy(id="self-a",self=true).canReceiveForward(group))
    }

    @Test fun forwardReviewSurvivesReceiptUpdatesButRejectsContentChanges() {
        val row = Entry("1","one",true,1,false)
        val original = listOf(row)
        assertTrue(sameSelection(original,listOf(row.copy(status="read"))))
        assertFalse(sameSelection(original,listOf(row.copy(text="edited"))))
        assertFalse(sameSelection(original,listOf(row.copy(deleted=true))))
        assertFalse(sameSelection(original,emptyList()))
    }

    @Test fun forwardingStopsWhenReviewedGroupChangesBetweenMessages() = withServer { server, api, _ ->
        val generator = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }
        val enc = generator.generateKeyPair()
        val me = Identity(ReaderKey("a".repeat(24), Envelope.encode(enc.public), enc.private), generator.generateKeyPair())
        val source = Chat("ab","Bob","",0,0,false,false,false)
        val target = source.copy(id="group-a",group=true,name="Team")
        val reviewed = listOf(Member("a","A",true,true,""))
        val data = org.json.JSONObject("""{"members":[{"userId":"a","me":true}],"devices":[]}""")
        data.getJSONArray("devices").put(org.json.JSONObject().put("id",me.reader.id).put("userId","a")
            .put("enc",me.reader.enc).put("sig",Envelope.encode(me.signing.public)))
        val approved = Directory("a",target,data).security(me,null).fingerprint
        server.enqueue(MockResponse().setBody(data.toString()))
        server.enqueue(MockResponse().setBody("""{"id":"5"}"""))
        data.getJSONArray("members").put(org.json.JSONObject().put("userId","b").put("me",false))
        server.enqueue(MockResponse().setBody(data.toString()))
        val rows = listOf(Entry("1","first",true,1,false),Entry("2","second",true,2,false))
        val failure = assertThrows(MessagingError::class.java) {
            forwardBatch(api,"a",me,approved,source,target,rows,reviewed) {}
        }
        assertTrue(failure.detail.startsWith("1 of 2 confirmed for Team. Membership changed"))
        assertEquals(3,server.requestCount)
        assertEquals("GET",server.takeRequest().method)
        assertEquals("POST",server.takeRequest().method)
        assertEquals("GET",server.takeRequest().method)
    }

    @Test fun refreshRetriesOnlyTemporaryFailuresWithinWindow() {
        for (code in listOf(408,429,500,503,504))
            assertTrue(retryAlertRefresh(ApiFailure(code,""),1,2))
        for (code in listOf(400,401,403,404,409))
            assertFalse(retryAlertRefresh(ApiFailure(code,""),1,2))
        assertTrue(retryAlertRefresh(java.io.IOException(),1,2))
        assertTrue(retryAlertRefresh(java.util.concurrent.TimeoutException(),1,2))
        assertFalse(retryAlertRefresh(java.io.IOException(),2,2))
        assertFalse(retryAlertRefresh(IllegalStateException(),1,2))
    }

    @Test fun tokenRotationUsesRefreshAndDoesNotReenrolOnConflict() = withServer { server, api, _ ->
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"PUSH_NOT_ENROLLED"}"""))
        val failure = assertThrows(ApiFailure::class.java) { api.register("rotated","binding",true) }
        assertFalse(retryAlertRefresh(failure,1,2))
        val sent = server.takeRequest()
        assertEquals("/api/android/push",sent.path)
        assertEquals("PUT",sent.method)
        val data = org.json.JSONObject(sent.body.readUtf8())
        assertEquals("binding",data.getString("binding"))
        assertEquals("rotated",data.getString("token"))
        assertTrue(data.getBoolean("refresh"))
        assertEquals(1,server.requestCount)
    }

    @Test fun notificationActionsRequireLiveOwnerAndCannotUnmute() {
        assertEquals("mute",callControl("mute","a","a","a",false))
        assertEquals("end",callControl("end","a","a","a",true))
        assertNull(callControl("mute","a","a","a",true))
        assertNull(callControl("unmute","a","a","a",true))
        assertNull(callControl("end","old","a","a",false))
        assertNull(callControl("end","a","a",null,false))
        assertNull(callControl("mute","a","b","a",false))
        assertNull(callControl("end",null,null,null,false))
    }

    @Test fun statusEncryptsOneBlobForTwoReviewedChats() = withServer { server, api, _ ->
        val gen = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }
        val enc = gen.generateKeyPair()
        val me = Identity(ReaderKey("a".repeat(24), Envelope.encode(enc.public), enc.private), gen.generateKeyPair())
        val chats = listOf("b","c").map { Chat("a$it",it,"",0,0,false,false,false) }
        val id = "ab".repeat(16)
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"$id"}"""))
        val responses = mutableListOf<String>()
        val directories = chats.associate { chat ->
            val data = org.json.JSONObject("""{"members":[{"userId":"a","me":true},{"userId":"${chat.name}","me":false}],"devices":[]}""")
            data.getJSONArray("devices").put(org.json.JSONObject().put("id", me.reader.id).put("userId","a")
                .put("enc", me.reader.enc).put("sig", Envelope.encode(me.signing.public)))
            data.getJSONArray("devices").put(org.json.JSONObject().put("id", chat.name.repeat(24)).put("userId", chat.name)
                .put("enc", Envelope.encode(gen.generateKeyPair().public)).put("sig", Envelope.encode(gen.generateKeyPair().public)))
            responses.add(data.toString())
            server.enqueue(MockResponse().setBody(data.toString()))
            chat.id to Directory("a", chat, data)
        }
        server.enqueue(MockResponse().setResponseCode(201).setBody("true"))
        val client = StatusClient(api, "a", { me }, { directories.getValue(it).security(me, null).fingerprint }, null)
        val original = "test status bytes".toByteArray()
        client.publish("only selected contacts", StatusDraft("image/png", original), chats) { _, _ -> }
        val blob = server.takeRequest()
        assertEquals("/api/updates/blob", blob.path)
        val encrypted = blob.body.readByteArray()
        assertEquals(original.size + 16, encrypted.size)
        chats.forEach { assertEquals("/api/chats/${it.id}/devices", server.takeRequest().path) }
        val commit = server.takeRequest()
        assertEquals("/api/updates", commit.path)
        assertEquals("POST", commit.method)
        val raw = commit.body.readUtf8()
        assertFalse(raw.contains("only selected contacts"))
        assertFalse(raw.contains("image/png"))
        val body = org.json.JSONObject(raw)
        assertEquals(id, body.getString("media"))
        val entries = body.getJSONArray("entries")
        assertEquals(2, entries.length())
        val list = org.json.JSONArray()
        for (i in chats.indices) {
            list.put(entries.getJSONObject(i).put("media",id).put("created",100).put("author","a")
                .put("name","Alice").put("own",true))
        }
        server.enqueue(MockResponse().setBody(list.toString()))
        val statuses = api.statuses()
        assertEquals("/api/updates", server.takeRequest().path)
        statuses.forEach {
            val content = directories.getValue(it.chat).openStatus(it, me, null)
            assertEquals("only selected contacts", content.text)
            server.enqueue(MockResponse().setBody(okio.Buffer().write(encrypted)))
            assertArrayEquals(original, api.statusBytes(id, checkNotNull(content.file)) { _, _ -> })
            assertEquals("/api/updates/media/$id", server.takeRequest().path)
        }
        server.enqueue(MockResponse().setBody("true"))
        api.deleteStatus()
        assertEquals("DELETE", server.takeRequest().method)

        // Cancellation after wrapping must leave the previous status intact.
        server.enqueue(MockResponse().setBody(responses.first()))
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            client.publish("cancelled", null, chats.take(1), beforeCommit = {
                throw kotlinx.coroutines.CancellationException()
            }) { _, _ -> }
        }
        assertEquals("/api/chats/ab/devices", server.takeRequest().path)
        assertNull(server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS))

        val unapproved = StatusClient(api, "a", { me }, { null }, null)
        assertThrows(MessagingError::class.java) {
            unapproved.publish("", StatusDraft("image/png", original), chats) { _, _ -> }
        }
        assertNull(server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS))
    }

    @Test fun liveMessagesArriveInOrderAndCanBeReadAtOnce() = withServer { server, api, _ ->
        server.enqueue(MockResponse().addHeader("Set-Cookie", cookie).setBody("""{"code":"LOGIN_SUCCESS"}"""))
        api.authenticate(Page.Login, form, "")
        fun message(id: String, own: Boolean = false) =
            """{"chat":"ab","op":"new","id":"$id","message":{"id":"$id","text":"","timestamp":5,"isOwn":$own,"e2ee":{"v":1}}}"""
        server.enqueue(MockResponse().addHeader("Content-Type", "text/event-stream").setBody(
            "retry: 3000\nevent: change\ndata: {}\n\n: heartbeat\n\n" +
            "event: message\ndata: ${message("7")}\n\nevent: message\ndata: ${message("8")}\n\nevent: message\ndata: broken\n\nevent: reset\ndata: {}\n\n"))
        val seen = kotlinx.coroutines.runBlocking { api.changes().toList() }
        assertEquals(listOf("change", "7", "8", "change", "reset"), seen.map {
            when (it) { is Live.Message -> it.row.getString("id"); Live.Reset -> "reset"; Live.Change -> "change"; is Live.Receipt -> "receipt" } })
        val live = seen[1] as Live.Message
        assertEquals("Hello", live.opened { Content("Hello") }?.text)
        assertEquals("7", live.opened { Content("Hello") }?.id)
        // Not readable here, one's own, or only a change to an old message: the chat is asked for instead.
        assertNull(live.opened { Content("Encrypted", readable = false) })
        assertNull(live.opened { error("unknown device") })
        assertNull((liveFrom("message", message("9", own = true)) as Live.Message).opened { Content("Mine") })
        assertNull(Live.Message("ab", "edit", live.row).opened { Content("Hello") })
    }

    @Test fun receiptsAndWhatToConfirmAreRead() {
        assertEquals(Live.Receipt("ab", 12, 9), liveFrom("receipt", """{"chat":"ab","delivered":"12","read":"9"}"""))
        assertEquals(Live.Change, liveFrom("receipt", """{"chat":"ab"}"""))
        fun live(row: String, op: String = "new") = Live.Message("ab", op, org.json.JSONObject(row))
        assertEquals("ab" to "7", live("""{"id":"7","isOwn":false}""").toConfirm())
        assertNull(live("""{"id":"7","isOwn":true}""").toConfirm())
        assertNull(live("""{"id":"7","isOwn":false}""", "edit").toConfirm())
        assertNull(live("""{"id":"7","isOwn":false,"system":"timer"}""").toConfirm())
        assertNull(live("""{"id":"x","isOwn":false}""").toConfirm())
    }

    @Test fun aKeptDeviceListIsCheckedByTheServer() = withServer { server, api, _ ->
        val chat = Chat("ab", "Bob", "", 0, 0, false, false, false)
        server.enqueue(MockResponse().setBody("""{"id":"5"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"6"}"""))
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"DEVICES_CHANGED"}"""))
        val envelope = org.json.JSONObject().put("v", 1)
        api.send(chat, envelope, null, allDevices = true, once = "client-id-1")
        val body = org.json.JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(body.getBoolean("allDevices"))
        assertEquals("client-id-1", body.getString("clientId"))
        // An older server refuses fields it doesn't know, so they are only there when asked for.
        api.send(chat, envelope, null)
        val plain = org.json.JSONObject(server.takeRequest().body.readUtf8())
        assertFalse(plain.has("allDevices") || plain.has("clientId"))
        val refused = assertThrows(ApiFailure::class.java) { api.send(chat, envelope, null, allDevices = true) }
        assertTrue(refused.staleDevices)
        assertFalse(ApiFailure(409, "OTHER").staleDevices)
        val data = """{"members":[{"userId":"a","me":true},{"userId":"b","me":false}],"devices":[]"""
        assertFalse(Directory("a", chat, org.json.JSONObject("$data}")).checked)
        assertTrue(Directory("a", chat, org.json.JSONObject("$data,\"checksDevices\":true}")).checked)
    }
}
