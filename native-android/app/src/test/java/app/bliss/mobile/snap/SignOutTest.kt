package app.bliss.mobile.snap

import app.bliss.mobile.EffectHistory
import app.bliss.mobile.clearSignedInTraces
import app.cash.paparazzi.Paparazzi
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Signing out leaves nothing that names the last account's chats, messages or media on the phone. */
class SignOutTest {
    @get:Rule val paparazzi = Paparazzi()

    @Test fun signOutRemovesTraces() {
        val context = paparazzi.context
        val cache = File(System.getProperty("java.io.tmpdir"), "bliss-signout-" + System.nanoTime()).apply { mkdirs() }
        val stores = mutableMapOf<String, MemoryPrefs>()
        val app = object : android.content.ContextWrapper(context) {
            override fun getCacheDir() = cache
            override fun getSharedPreferences(name: String, mode: Int) = stores.getOrPut(name) { MemoryPrefs() }
        }
        EffectHistory.setAuto(app, false)
        assertTrue(EffectHistory.first(app, "chat1:msg1"))
        EffectHistory.openGift(app, "chat1:msg2")
        app.getSharedPreferences("bliss-emoji", 0).edit().putString("recent", "😀 🎉").commit()
        File(cache, "capture").apply { mkdirs() }.resolve("photo.jpg").writeText("x")
        File(cache, "voice-1.m4a").writeText("x")
        val other = File(cache, "keep.txt").apply { writeText("x") }

        clearSignedInTraces(app)

        assertTrue("an effect can play again for the next account", EffectHistory.first(app, "chat1:msg1"))
        assertFalse(EffectHistory.giftOpened(app, "chat1:msg2"))
        assertFalse(app.getSharedPreferences("bliss-emoji", 0).contains("recent"))
        assertFalse(File(cache, "capture").exists())
        assertFalse(File(cache, "voice-1.m4a").exists())
        assertTrue(other.exists())
        assertFalse("the auto-play setting is a device preference and stays", EffectHistory.auto(app))
        cache.deleteRecursively()
    }
}

/** A working SharedPreferences for tests; the renderer's own is a stub. */
private class MemoryPrefs : android.content.SharedPreferences {
    private val values = mutableMapOf<String, Any?>()
    override fun getAll(): Map<String, *> = values.toMap()
    override fun getString(key: String, def: String?) = values[key] as String? ?: def
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: Set<String>?) = values[key] as Set<String>? ?: def
    override fun getInt(key: String, def: Int) = values[key] as Int? ?: def
    override fun getLong(key: String, def: Long) = values[key] as Long? ?: def
    override fun getFloat(key: String, def: Float) = values[key] as Float? ?: def
    override fun getBoolean(key: String, def: Boolean) = values[key] as Boolean? ?: def
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private val removed = mutableSetOf<String>()
        private var wipe = false
        override fun putString(k: String, v: String?) = apply { changes[k] = v }
        override fun putStringSet(k: String, v: Set<String>?) = apply { changes[k] = v }
        override fun putInt(k: String, v: Int) = apply { changes[k] = v }
        override fun putLong(k: String, v: Long) = apply { changes[k] = v }
        override fun putFloat(k: String, v: Float) = apply { changes[k] = v }
        override fun putBoolean(k: String, v: Boolean) = apply { changes[k] = v }
        override fun remove(k: String) = apply { removed += k }
        override fun clear() = apply { wipe = true }
        override fun commit(): Boolean {
            if (wipe) values.clear()
            removed.forEach(values::remove)
            values.putAll(changes)
            return true
        }
        override fun apply() { commit() }
    }
}
