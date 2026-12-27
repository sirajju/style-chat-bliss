package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class MessageCardTest {
    private fun history(card: String, extra: String = "") = historyFrom(
        """[{"id":"42","timestamp":15,"text":"caption","card":$card$extra}]"""
    ).single()

    @Test fun contactOmitsUnselectedFieldsAndKeepsCaptionSeparate() {
        val card = MessageCard.Contact("Ada", "", "ada@example.com")
        assertFalse(card.json().has("phone"))
        val row = history(card.json().toString())
        assertEquals(card, row.card)
        assertEquals("caption", row.text)
        assertTrue(row.matchesSearch("EXAMPLE"))
        assertFalse(row.copy(own = true, encrypted = true).editable)
        assertFalse(row.canForward)
        assertTrue(offlineEntries(listOf(row)).isEmpty())
        val phone = MessageCard.Contact("Ada", "+1 (234) 567-8901", "")
        assertFalse(phone.json().has("email"))
        assertEquals(phone, MessageCard.parse(phone.json()))
    }

    @Test fun locationBoundariesAndUntrustedLabels() {
        val place = history("""{"type":"location","lat":-90,"lng":180,"label":"https://example.com","acc":4.2}""").card as MessageCard.Place
        assertEquals("https://www.openstreetmap.org/?mlat=-90.0&mlon=180.0#map=17/-90.0/180.0", place.mapsUrl)
        assertEquals(place, MessageCard.parse(place.json()))
        assertEquals(MessageCard.Place(0.0, 0.0), history("""{"type":"location","lat":0,"lng":0}""").card)
    }

    @Test fun malformedCardsAreIsolated() {
        for (card in listOf(
            """{"type":"contact","name":"Missing details"}""",
            """{"type":"contact","name":"X","phone":"tel:1234"}""",
            """{"type":"contact","name":"X","email":"x@a b"}""",
            """{"type":"location","lat":null,"lng":1}""",
            """{"type":"location","lat":91,"lng":1}""",
            """{"type":"location","lat":0,"lng":181}""",
            """{"type":"location","lat":0,"lng":1,"acc":-1}""",
            """{"type":"unknown"}"""
        )) {
            // N58: an unreadable card never hides the message; its text shows instead.
            val row = history(card)
            assertTrue(row.readable)
            assertNull(row.card)
            assertEquals("caption", row.text)
        }
        assertThrows(IllegalArgumentException::class.java) { MessageCard.Place(Double.NaN, 0.0) }
    }

    @Test fun deletedOrUnverifiedRowsNeverExposePlaintextFallback() {
        val raw = MessageCard.Place(1.0, 2.0).json().toString()
        assertNull(history(raw, ""","deleted":true""").card)
        assertNull(history(raw, ""","e2ee":{}""").card)
    }
}
