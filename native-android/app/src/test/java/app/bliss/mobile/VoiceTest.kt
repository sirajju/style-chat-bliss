package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VoiceTest {
    @Test fun waveformMatchesTheWebEncoding() {
        val levels = List(300) { i -> if (i < 150) .2f else .8f }
        val encoded = checkNotNull(encodeWaveform(levels))
        val bars = waveformBars(encoded)
        assertEquals(64, bars.size)
        // Normalised to the loudest bar, like the web's describeAudio, with a floor of 8/255.
        assertEquals(1f, bars.max(), 0.001f)
        assertTrue(bars.first() in .2f..0.3f)
        assertTrue(validWaveform(encoded))
        assertNull(encodeWaveform(emptyList()))
        assertNull(encodeWaveform(List(10) { 0f }))
        assertTrue(waveformBars("not base64 !!").isEmpty())
        assertTrue(waveformBars(null).isEmpty())
        assertFalse(validWaveform("a".repeat(401)))
        assertFalse(validWaveform("abc=/"))
    }

    @Test fun durationAndWaveformTravelInTheEnvelope() {
        val wave = checkNotNull(encodeWaveform(List(64) { it / 64f + .1f }))
        val (info, sealed) = MediaInfo.seal("voice-20261224-101500.m4a", "audio/mp4", ByteArray(100) { 1 },
            duration = 12_345, waveform = wave)
        val meta = info.metadata()
        assertEquals(12_345, meta.getInt("d"))
        assertEquals(wave, meta.getString("wf"))
        val back = MediaInfo.parse(JSONObject(meta.toString()))
        assertEquals(12_345, back.duration)
        assertEquals(wave, back.waveform)
        assertTrue(back.voiceNote)
        assertArrayEquals(ByteArray(100) { 1 }, back.open(sealed))
    }

    @Test fun malformedHintsAreIgnoredNotFatal() {
        val (info, _) = MediaInfo.seal("song.mp3", "audio/mpeg", ByteArray(10) { 2 })
        val meta = info.metadata()
        assertFalse(meta.has("d")); assertFalse(meta.has("wf"))
        val odd = MediaInfo.parse(JSONObject(meta.toString()).put("d", -5).put("wf", "<script>"))
        assertNull(odd.duration); assertNull(odd.waveform)
        assertFalse(odd.voiceNote)
        // The web writes a rounded number; a float still reads.
        assertEquals(1500, MediaInfo.parse(JSONObject(meta.toString()).put("d", 1500.0)).duration)
        // Notes recorded by older Android builds are still voice notes.
        assertTrue(MediaInfo.parse(JSONObject(meta.toString()).put("n", "Voice message.m4a")).voiceNote)
    }

    @Test fun clockReadsLikeWhatsApp() {
        assertEquals("0:00", voiceClock(0))
        assertEquals("0:07", voiceClock(7_900))
        assertEquals("1:05", voiceClock(65_000))
        assertEquals("15:00", voiceClock(VOICE_LIMIT_MS.toLong()))
    }
}
