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

    companion object {
        fun parse(obj: JSONObject): MessageCard {
            fun field(key: String) = if (obj.has(key)) (obj.get(key) as String).trim() else ""
            fun number(key: String) = (obj.get(key) as Number).toDouble()
            return when (obj.getString("type")) {
                "contact" -> Contact(field("name"), field("phone"), field("email"))
                "location" -> Place(number("lat"), number("lng"), if (obj.has("acc")) number("acc") else 0.0, field("label"))
                else -> error("Unknown card")
            }
        }
    }
}
