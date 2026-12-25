package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Locale
import java.util.TimeZone

class N58Test {
    private val jpeg = java.util.Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3))

    private fun history(card: String, text: String = "") = historyFrom(
        JSONArray().put(JSONObject().put("id", "42").put("timestamp", 15).put("text", text).put("card", JSONObject(card))).toString()
    ).single()

    // ---- 1. Status replies and reactions ----

    @Test fun statusCardRoundTripAndReaction() {
        val reply = MessageCard.Status("bob:1767182400", "bob", "image", "Sunset", jpeg)
        assertEquals(reply, MessageCard.parse(reply.json()))
        assertFalse(reply.json().has("emoji"))
        val reaction = MessageCard.Status("s1", "bob", "text", "", emoji = "🔥")
        assertEquals(reaction, MessageCard.parse(JSONObject(reaction.json().toString())))
        assertEquals("🔥 Reacted to status", reaction.title)
        assertEquals("Status", reply.title)
        assertEquals(reply, history(reply.json().toString(), "Looks great").card)
    }

    @Test fun statusCardValidation() {
        val bad = listOf<() -> MessageCard>(
            { MessageCard.Status("s1", "bob", "audio") },
            { MessageCard.Status("s1", "bob", "text", "x".repeat(121)) },
            { MessageCard.Status("s1", "bob", "text", emoji = "👍") },
            { MessageCard.Status("bad id!", "bob", "text") },
            { MessageCard.Status("s1", "bob", "image", thumb = "not base64 at all!") },
            { MessageCard.Status("s1", "bob", "image", thumb = java.util.Base64.getEncoder().encodeToString(ByteArray(7000) { -1 })) },
            { MessageCard.Status("s1", "bob", "image", thumb = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))) }
        )
        for (make in bad) assertThrows(IllegalArgumentException::class.java) { make() }
        // Unknown fields are rejected by the strict parser; the received message still shows its text.
        val extra = MessageCard.Status("s1", "bob", "text").json().put("tracking", "x")
        assertThrows(IllegalArgumentException::class.java) { MessageCard.parse(extra) }
        val row = history(extra.toString(), "Nice!")
        assertNull(row.card)
        assertTrue(row.readable)
        assertEquals("Nice!", row.text)
    }

    @Test fun statusIdsMatchServerIdOrOwnerAndTime() {
        val row = StatusRow("bob", "Bob", "chat", 1767182400, false, JSONObject().put("sig", "a"), null)
        assertEquals("bob:1767182400", row.statusId())
        assertTrue(MessageCard.Status(row.statusId(), "bob", "text").matches(row))
        assertFalse(MessageCard.Status(row.statusId(), "eve", "text").matches(row))
        // Always owner and time, like the web, even if a server id appears later.
        val withId = StatusRow("bob", "Bob", "chat", 5, false, JSONObject().put("sig", "a"), null, "abc123")
        assertEquals("bob:5", withId.statusId())
        assertFalse(MessageCard.Status("abc123", "bob", "text").matches(withId))
        assertFalse(MessageCard.Status("bob:6", "bob", "text").matches(withId))
        assertEquals("a b", statusPreview("  a\n  b "))
        assertEquals(120, statusPreview("x".repeat(500)).length)
    }

    // ---- 2. Text size and chat font ----

    @Test fun textSizeScales() {
        assertEquals(listOf(0.875f, 1f, 1.15f, 1.3f), ChatTextSize.entries.map { it.scale })
        assertEquals(listOf("Small", "Default", "Large", "Extra large"), ChatTextSize.entries.map { it.label })
        assertEquals(14f * 1.3f, chatTextSp(14f, ChatTextSize.ExtraLarge), 0.0001f)
        assertEquals(12.25f, chatTextSp(14f, ChatTextSize.Small), 0.0001f)
        assertEquals(ChatTextSetting(), chatTextSetting(null, "Comic"))
        assertEquals(ChatTextSetting(ChatTextSize.Large, ChatFont.Serif), chatTextSetting("Large", "Serif"))
        assertEquals(listOf("System", "Rounded", "Serif", "Monospace"), ChatFont.entries.map { it.label })
    }

    // ---- 3. Events with RSVP ----

    @Test fun eventCardRoundTripAndValidation() {
        val event = MessageCard.Event("Dinner", 1767182400, 1767189600, false, "Kochi", "Bring cake")
        val json = event.json()
        assertEquals("Dinner", json.getString("title"))
        assertEquals(1767182400L, json.getLong("start"))
        assertFalse(json.getBoolean("allDay"))
        assertEquals(event, MessageCard.parse(JSONObject(json.toString())))
        assertEquals("📅 Dinner", event.title)
        val allDay = MessageCard.Event("Holiday", localMidnight(2026, 12, 31, TimeZone.getTimeZone("Asia/Kolkata")), allDay = true)
        assertFalse(allDay.json().has("end"))
        assertEquals(allDay, MessageCard.parse(allDay.json()))
        assertEquals(1798655400L, allDay.start) // 2026-12-31 00:00 IST in UTC seconds
        for (make in listOf<() -> MessageCard>(
            { MessageCard.Event("", 10) }, { MessageCard.Event("x".repeat(121), 10) },
            { MessageCard.Event("A", 10, 10) }, { MessageCard.Event("A", 10, 5) },
            { MessageCard.Event("A", 10, place = "p".repeat(201)) }, { MessageCard.Event("A", 10, note = "n".repeat(501)) }
        )) assertThrows(IllegalArgumentException::class.java) { make() }
        assertThrows(Exception::class.java) { MessageCard.parse(json.put("start", 1.5)) }
        assertThrows(Exception::class.java) { MessageCard.parse(event.json().put("colour", "red")) }
        assertNull(history(event.json().put("start", "soon").toString(), "").card)
        assertEquals(cardFallbackText(""), history(event.json().put("start", "soon").toString(), "").text)
    }

    @Test fun eventTimeAndEnded() {
        val utc = TimeZone.getTimeZone("UTC")
        val text = eventWhen(1767182400, 1767189600, false, Locale.US, utc)
        assertTrue(text, text.startsWith("Wednesday, December 31, 2025"))
        assertTrue(text, text.contains("12:00") && text.contains("2:00"))
        assertTrue(eventWhen(1767182400, null, true, Locale.US, utc).endsWith("All day"))
        val event = MessageCard.Event("A", 1000, 2000)
        assertFalse(eventEnded(event, 1999))
        assertTrue(eventEnded(event, 2000))
        assertFalse(eventEnded(MessageCard.Event("C", 1000), 999))
        assertTrue(eventEnded(MessageCard.Event("C", 1000), 1000)) // timed, no end: ended at the start
        val day = MessageCard.Event("B", 1767182400 - 43200, allDay = true) // 2025-12-31 00:00 UTC
        assertFalse(eventEnded(day, 1767225599, utc))
        assertTrue(eventEnded(day, 1767225600, utc))
        assertEquals("Sam: Going · 📅 Dinner", rsvpLine("Sam", MessageCard.Rsvp("1", "going"), "Dinner"))
        assertEquals("Sam: Going", rsvpLine("Sam", MessageCard.Rsvp("1", "going"), null))
    }

    @Test fun rsvpRoundTripAndValidation() {
        val rsvp = MessageCard.Rsvp("123", "maybe")
        assertEquals(rsvp, MessageCard.parse(rsvp.json()))
        assertEquals("Maybe", rsvp.title)
        assertThrows(IllegalArgumentException::class.java) { MessageCard.Rsvp("123", "yes") }
        assertThrows(IllegalArgumentException::class.java) { MessageCard.Rsvp("abc", "going") }
        assertThrows(IllegalArgumentException::class.java) { MessageCard.Rsvp("0", "going") }
        assertEquals("Sam: Can't go", rsvpPreview("Sam", MessageCard.Rsvp("1", "no")))
    }

    @Test fun rsvpLatestPerPersonWins() {
        fun answer(id: Long, time: Long, own: Boolean, who: String, value: String, event: String = "7") =
            Entry(id.toString(), "", own, time, false, authorId = who, card = MessageCard.Rsvp(event, value))
        val rows = listOf(
            answer(10, 100, true, "", "going"),
            answer(11, 101, false, "sam", "maybe"),
            answer(12, 102, false, "ana", "going"),
            answer(13, 103, false, "sam", "no"),
            answer(14, 104, true, "", "maybe"),
            answer(15, 105, false, "ana", "going", event = "8"),
            answer(16, 106, false, "zed", "going").copy(deleted = true)
        )
        val tally = rsvpTally(rows, "7")
        assertEquals(RsvpTally(going = 1, maybe = 1, no = 1, mine = "maybe"), tally)
        assertEquals("1 going · 1 maybe · 1 can't go", tally.summary)
        assertEquals("", rsvpTally(rows, "99").summary)
        // Same second: the later message id wins.
        val tie = listOf(answer(21, 200, false, "sam", "no"), answer(20, 200, false, "sam", "going"))
        assertEquals("no", rsvpTally(tie, "7").let { if (it.no == 1) "no" else "going" })
    }

    @Test fun eventsAndRsvpsTravelEncrypted() {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val enc = generator.generateKeyPair()
        val me = Identity(ReaderKey("a".repeat(24), Envelope.encode(enc.public), enc.private), generator.generateKeyPair())
        val chat = Chat("self-1", "Me", "", 0, 0, false, false, false, self = true)
        val device = JSONObject().put("id", me.reader.id).put("userId", "me")
            .put("enc", me.reader.enc).put("sig", Envelope.encode(me.signing.public))
        val data = JSONObject().put("self", true).put("encrypted", true)
            .put("members", JSONArray().put(JSONObject().put("me", true).put("userId", "me")))
            .put("devices", JSONArray().put(device))
        val dir = Directory("me", chat, data)
        val approved = dir.security(me, null).fingerprint
        for (card in listOf(MessageCard.Event("Dinner", 1767182400), MessageCard.Rsvp("5", "going"),
            MessageCard.Status("bob:1", "bob", "text", "hi", emoji = "😂"))) {
            val sealed = dir.encrypt(me, approved, "", card = card)
            val content = dir.decrypt(JSONObject().put("isOwn", true).put("e2ee", sealed), me, null)
            assertEquals(card, content.card)
            assertTrue(content.readable)
        }
        // A card this version does not know still shows the message text.
        val unknown = Envelope.encryptPayload(chat.id, me, listOf(Device(me.reader.id, "me", me.reader.enc, Envelope.encode(me.signing.public))),
            JSONObject().put("t", "Poll: lunch?").put("c", JSONObject().put("type", "poll").put("options", JSONArray().put("a"))))
        val content = dir.decrypt(JSONObject().put("isOwn", true).put("e2ee", unknown), me, null)
        assertNull(content.card)
        assertEquals("Poll: lunch?", content.text)
        assertTrue(content.readable)
    }

    // ---- 4. Photo quality ----

    @Test fun photoQualityLimits() {
        assertEquals(1600 to 80, PhotoQuality.Standard.longest to PhotoQuality.Standard.jpeg)
        assertEquals(4096 to 92, PhotoQuality.HD.longest to PhotoQuality.HD.jpeg)
        assertEquals(1600 to 1200, photoTarget(4000, 3000, PhotoQuality.Standard))
        assertEquals(4096 to 3072, photoTarget(4000 * 2, 3000 * 2, PhotoQuality.HD))
        assertEquals(900 to 1600, photoTarget(1800, 3200, PhotoQuality.Standard))
        assertEquals(800 to 600, photoTarget(800, 600, PhotoQuality.Standard)) // never upscaled
        assertEquals(4000 to 3000, photoTarget(4000, 3000, PhotoQuality.HD))
        assertEquals(1600 to 1, photoTarget(10000, 2, PhotoQuality.Standard))
        assertEquals(2, decodeStep(4000, 1600))
        assertEquals(1, decodeStep(1600, 1600))
        assertEquals(4, decodeStep(8000, 1600))
        assertTrue(recompressible("image/jpeg", null, photo = true))
        assertTrue(recompressible("image/PNG", null, photo = true))
        assertFalse(recompressible("image/gif", null, photo = true))
        assertFalse(recompressible("image/png", "sticker", photo = true))
        assertFalse(recompressible("image/jpeg", null, photo = false)) // documents
        assertFalse(recompressible("video/mp4", null, photo = true))
    }

    @Test fun hdFlagTravelsInMediaMetadataOnly() {
        val (hd, _) = MediaInfo.seal("p.jpg", "image/jpeg", byteArrayOf(1, 2, 3), hd = true)
        assertTrue(hd.metadata().getBoolean("hd"))
        assertTrue(MediaInfo.parse(hd.metadata()).hd)
        val (plain, _) = MediaInfo.seal("p.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        assertFalse(plain.metadata().has("hd"))
        assertFalse(MediaInfo.parse(plain.metadata()).hd)
        val (video, _) = MediaInfo.seal("v.mp4", "video/mp4", byteArrayOf(1, 2, 3), hd = true)
        assertFalse(video.hd)
    }

    // ---- 5. Several accounts ----

    @Test fun accountSlots() {
        assertEquals("", slotSpace(0))
        assertEquals("-a4", slotSpace(4))
        assertThrows(IllegalArgumentException::class.java) { slotSpace(5) }
        val list = listOf(SavedAccount(0, "u1", "Ana", "ana@example.com"), SavedAccount(2, "u2", "Sam"))
        assertEquals(list, decodeAccounts(encodeAccounts(list)))
        assertEquals(emptyList<SavedAccount>(), decodeAccounts("not json"))
        assertEquals(listOf(SavedAccount(1, "u", "A")),
            decodeAccounts(encodeAccounts(listOf(SavedAccount(1, "u", "A"), SavedAccount(1, "v", "B")))))
        assertEquals(1, freeSlot(list, 0))
        assertEquals(3, freeSlot(list + SavedAccount(1, "u3", "C"), 0))
        assertNull(freeSlot((0 until 5).map { SavedAccount(it, "u$it", "") }, 0))
        // Signing in as someone already on the phone moves them to the new slot.
        val (next, replaced) = rememberAccount(list, SavedAccount(3, "u2", "Sam"))
        assertEquals(listOf(0, 3), next.map { it.slot })
        assertEquals(listOf(2), replaced.map { it.slot })
    }
}
