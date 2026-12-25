package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec

class RecoveryKeyTest {
    private fun fixture(name: String) = JSONObject(checkNotNull(javaClass.classLoader?.getResourceAsStream("$name-v1.json"))
        .bufferedReader().use { it.readText() })

    @Test fun codeMatchesWebAlphabetAndFormat() {
        // newRecoveryCode in src/lib/e2ee.ts for bytes i*37+5.
        val bytes = ByteArray(24) { (it * 37 + 5).toByte() }
        assertEquals("5AFM-SY38-DJQW-16BG-NTZ4-9EKR", Envelope.recoveryCode(bytes))
        val made = Envelope.recoveryCode()
        assertTrue(made.matches(Regex("([0-9A-HJKMNP-TV-Z]{4}-){5}[0-9A-HJKMNP-TV-Z]{4}")))
        assertEquals(made.replace("-", ""), Envelope.normalizeRecoveryCode(made.lowercase().replace("-", " ")))
        assertNull(Envelope.normalizeRecoveryCode("ABCD"))
        assertEquals("0111" + "A".repeat(20), Envelope.normalizeRecoveryCode("oIlL" + "a".repeat(20)))
    }

    @Test fun pkcs8IsByteIdenticalToWebCryptoExport() {
        val bob = fixture("e2ee-envelope").getJSONObject("devices").getJSONObject("bob")
        val exported = bob.getString("encPkcs8").bytes64()
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(exported)) as ECPrivateKey
        assertArrayEquals(exported, Envelope.pkcs8(key.s, bob.getString("enc").bytes64()))
    }

    @Test fun sealMatchesWebAlgorithmForSameInputs() {
        // Produced by WebCrypto with the steps of createRecovery (PBKDF2-SHA256 300000, AES-256-GCM,
        // AAD "bliss-e2ee-v1 recovery|<user>", body JSON.stringify({k, p})) for fixed salt and iv.
        val bob = fixture("e2ee-envelope").getJSONObject("devices").getJSONObject("bob")
        val sealed = Envelope.seal("user-vector", "ABCD-EFGH-JKMN-PQRS-TVWX-YZ01", bob.getString("encPkcs8").bytes64(),
            bob.getString("enc").bytes64(), ByteArray(16) { it.toByte() }, ByteArray(12) { (200 + it).toByte() })
        assertEquals(1, sealed.getInt("v"))
        assertEquals(300000, sealed.getInt("iter"))
        assertEquals("AAECAwQFBgcICQoLDA0ODw", sealed.getString("salt"))
        assertEquals("yMnKy8zNzs_Q0dLT", sealed.getString("iv"))
        assertEquals("MKhMkK9aRCq_MLI2G6xZ4cCB0isXVMSS-dHTnTZN4vPvz6hELLemV3gpbVgTnV8Os7iV4Uh0Fpc0Wl_blmRDMlyUtLWbFYwb6AKKntRx6OoGMVbZZVwCxZUI7WDP1b4dFXwPCk1OrTi8zC0yJk186E6I6DxF-O2_1jAnv2BI1rr-4iqfdc9jrq-RcVasDwfFhURi4c7MpXXfMZpu5lITOolh0LKtGixpkzanaf7mTM7uENPqadxJGZpROFFK_4OB17c-OTLddYNjxJXQLP9nLDF04crD_V6oXOLL910aT1bbYte_UIDoCI3aDw7EStFEbtzKPtbmZsuwplss_8e03LXXh8bF5IWaaG0SI7YK2e3zzTh3LJFgglyK5p3e6C5O5ZTrIX44U0E9gNv-wSY",
            sealed.getString("ct"))
    }

    @Test fun createdKeyOpensWithExistingRecoverPathAndReadsMessages() {
        val made = Envelope.createRecovery("user-me", iter = 100000)
        assertNotEquals(made.enc, made.sig)
        assertTrue(made.code.matches(Regex("([0-9A-Z]{4}-){5}[0-9A-Z]{4}")))
        val sealed = made.sealed
        assertEquals(16, sealed.getString("salt").bytes64().size)
        assertEquals(12, sealed.getString("iv").bytes64().size)
        val reader = Envelope.recover("user-me", "rec-1", made.code.lowercase(), sealed)
        assertEquals(made.enc, reader.enc)
        assertThrows(Exception::class.java) { Envelope.recover("someone-else", "rec-1", made.code, sealed) }

        // A message sent to the recovery device decrypts with the restored key.
        fun pair() = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }
        val enc = pair(); val sig = pair()
        val me = Identity(ReaderKey("dev-1", Envelope.encode(enc.public), enc.private), sig)
        val sender = Device("dev-1", "user-me", me.reader.enc, Envelope.encode(sig.public))
        val backup = Device("rec-1", "user-me", made.enc, made.sig, recovery = true)
        val e = Envelope.encrypt("chat-1", me, listOf(sender, backup), "hello")
        assertEquals("hello", Envelope.decrypt("chat-1", e, sender, reader).getString("t"))
    }
}
