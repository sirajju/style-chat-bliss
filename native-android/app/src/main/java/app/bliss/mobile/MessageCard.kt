package app.bliss.mobile

import org.json.JSONObject

/** The same structured payload as web cards.ts. Never put these fields in the plaintext send request. */
sealed interface MessageCard {
    val title: String
    val details: String
    fun json(): JSONObject

    data class Contact(val name: String, val phone: String, val email: String) : MessageCard {
        init {
            require(name.isNotBlank() && name.length <= 100)
            require(phone.isNotBlank() || email.isNotBlank())
            require(phone.isEmpty() || (phone.length <= 40 && phone.matches(Regex("""\+?[0-9 ().-]{3,40}"""))))
            require(email.isEmpty() || (email.toByteArray().size <= 254 &&
                email.matches(Regex("""[^@\s<>"]+@[^@\s<>"]+"""))))
            require(listOf(name, phone, email).none { it.any(Char::isISOControl) })
        }
        override val title get() = "👤 $name"
        override val details get() = listOf(phone, email).filter(String::isNotEmpty).joinToString("\n")
        override fun json() = JSONObject().put("type", "contact").put("name", name).apply {
            if (phone.isNotEmpty()) put("phone", phone)
            if (email.isNotEmpty()) put("email", email)
        }
    }

    data class Place(val lat: Double, val lng: Double, val acc: Double = 0.0, val label: String = "") : MessageCard {
        init {
            require(lat in -90.0..90.0 && lng in -180.0..180.0 && acc in 0.0..100000.0)
            require(label.length <= 200 && label.none(Char::isISOControl))
        }
        override val title get() = "📍 " + label.ifBlank { "Location" }
        val coordinates get() = "$lat, $lng"
        override val details get() = coordinates + if (acc > 0) "\n±${kotlin.math.ceil(acc).toInt()} m" else ""
        val mapsUrl get() = "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=17/$lat/$lng"
        override fun json() = JSONObject().put("type", "location").put("lat", lat).put("lng", lng).apply {
            if (acc > 0) put("acc", acc)
            if (label.isNotEmpty()) put("label", label)
        }
    }

    /** N58: an event. [start] and [end] are Unix seconds (UTC); all-day events start at local midnight. */
    data class Event(val name: String, val start: Long, val end: Long? = null, val allDay: Boolean = false,
                     val place: String = "", val note: String = "") : MessageCard {
        init {
            require(name.isNotBlank() && name.length <= 120 && name.none(Char::isISOControl))
            require(start in 1..253402300799L && (end == null || end in (start + 1)..253402300799L))
            require(place.length <= 200 && place.none(Char::isISOControl))
            require(note.length <= 500 && note.none { it.isISOControl() && it != '\n' })
        }
        override val title get() = "📅 $name"
        override val details get() = listOf(eventWhen(start, end, allDay), place, note).filter(String::isNotEmpty).joinToString("\n")
        override fun json() = JSONObject().put("type", "event").put("title", name).put("start", start).apply {
            if (end != null) put("end", end)
            put("allDay", allDay)
            if (place.isNotEmpty()) put("place", place)
            if (note.isNotEmpty()) put("note", note)
        }
    }

    /** N58: an answer to the event in message [event]. Sent with empty text; the latest per person wins. */
    data class Rsvp(val event: String, val answer: String) : MessageCard {
        init { require(event.matches(Regex("[1-9][0-9]{0,18}")) && answer in rsvpAnswers) }
        override val title get() = rsvpLabel(answer)
        override val details get() = ""
        override fun json() = JSONObject().put("type", "rsvp").put("event", event).put("answer", answer)
    }

    /** N58: a reply or reaction to a status. With [emoji] and empty text it is a reaction. */
    data class Status(val status: String, val owner: String, val kind: String, val preview: String = "",
                      val thumb: String = "", val emoji: String = "") : MessageCard {
        init {
            require(status.matches(statusIdPattern) && owner.matches(Regex("[A-Za-z0-9_-]{1,80}")))
            require(kind in setOf("text", "image", "video"))
            require(preview.length <= 120 && preview.none(Char::isISOControl))
            require(emoji.isEmpty() || emoji in statusReactions)
            require(thumb.isEmpty() || thumb.length <= 8192 && runCatching {
                val bytes = java.util.Base64.getDecoder().decode(thumb)
                bytes.size in 3..6144 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
            }.getOrDefault(false))
        }
        override val title get() = if (emoji.isNotEmpty()) "$emoji Reacted to status" else "Status"
        override val details get() = preview
        val thumbBytes: ByteArray? get() = thumb.takeIf { it.isNotEmpty() }?.let { java.util.Base64.getDecoder().decode(it) }
        override fun json() = JSONObject().put("type", "status").put("status", status).put("owner", owner).put("kind", kind)
            .put("preview", preview).apply {
                if (thumb.isNotEmpty()) put("thumb", thumb)
                if (emoji.isNotEmpty()) put("emoji", emoji)
            }
    }

    companion object {
        private val eventKeys = setOf("type", "title", "start", "end", "allDay", "place", "note")
        private val rsvpKeys = setOf("type", "event", "answer")
        private val statusKeys = setOf("type", "status", "owner", "kind", "preview", "thumb", "emoji")

        fun parse(obj: JSONObject): MessageCard {
            fun field(key: String) = if (obj.has(key)) (obj.get(key) as String).trim() else ""
            fun number(key: String) = (obj.get(key) as Number).toDouble()
            fun seconds(key: String): Long {
                val value = number(key)
                require(value == Math.floor(value) && !value.isInfinite())
                return value.toLong()
            }
            fun only(keys: Set<String>) = require(obj.keys().asSequence().all { it in keys })
            return when (obj.getString("type")) {
                "contact" -> Contact(field("name"), field("phone"), field("email"))
                "location" -> Place(number("lat"), number("lng"), if (obj.has("acc")) number("acc") else 0.0, field("label"))
                "event" -> {
                    only(eventKeys)
                    Event(field("title"), seconds("start"), if (obj.has("end") && !obj.isNull("end")) seconds("end") else null,
                        if (obj.has("allDay")) obj.get("allDay") as Boolean else false, field("place"),
                        if (obj.has("note")) (obj.get("note") as String).trim() else "")
                }
                "rsvp" -> {
                    only(rsvpKeys)
                    Rsvp(obj.get("event") as String, obj.get("answer") as String)
                }
                "status" -> {
                    only(statusKeys)
                    Status(obj.get("status") as String, obj.get("owner") as String, obj.get("kind") as String,
                        if (obj.has("preview")) obj.get("preview") as String else "",
                        if (obj.has("thumb")) obj.get("thumb") as String else "",
                        if (obj.has("emoji")) obj.get("emoji") as String else "")
                }
                else -> error("Unknown card")
            }
        }

        /** Received cards: anything unknown, malformed or oversized is dropped and the message text shown instead. */
        fun parseOrNull(obj: JSONObject?): MessageCard? = obj?.let { runCatching { parse(it) }.getOrNull() }
    }
}

/** What a message shows when its card could not be read: its own text, or a short note. Never hidden. */
internal fun cardFallbackText(text: String) = text.ifBlank { "This message isn't supported on this version of Bliss." }
