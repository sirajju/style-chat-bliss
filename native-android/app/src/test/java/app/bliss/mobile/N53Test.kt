package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class N53Test {
    private fun links(text: String) = linkRanges(text).map { (range, href) -> text.substring(range) to href }

    @Test fun findsHttpLinksAndDropsTrailingPunctuation() {
        assertEquals(listOf("https://bliss.example/a?b=1" to "https://bliss.example/a?b=1"),
            links("see https://bliss.example/a?b=1."))
        assertEquals(listOf("http://x.io/path" to "http://x.io/path", "https://y.io" to "https://y.io"),
            links("(http://x.io/path) and https://y.io!"))
        // A closing bracket that belongs to the link stays.
        assertEquals("https://en.wikipedia.org/wiki/Bliss_(band)", links("https://en.wikipedia.org/wiki/Bliss_(band)").single().first)
        assertEquals("https://e.com/x", links("\"https://e.com/x\"").single().first)
        // The scheme is lower-cased so browsers match it; the rest is kept.
        assertEquals("https://Example.com/A", links("HTTPS://Example.com/A").single().second)
    }

    @Test fun ignoresOtherSchemesAndBareText() {
        assertTrue(links("javascript:alert(1) file:///etc/passwd intent://x#Intent;end ftp://a.b mailto:a@b.c www.x.com").isEmpty())
        assertTrue(links("https:// nothing").isEmpty())
        assertFalse(hasLink("javascript://%0aalert(1)"))
        assertTrue(hasLink("go to http://a.b"))
        assertNull(safeLink("javascript:alert(1)"))
        assertNull(safeLink("data:text/html,hi"))
        assertNull(safeLink("https://"))
        assertEquals("http://a.b", safeLink("HTTP://a.b"))
        // A link hidden after another scheme still opens only as http(s).
        assertEquals(listOf("https://ok.example" to "https://ok.example"), links("javascript:https://ok.example"))
    }

    @Test fun rangesPointIntoTheText() {
        val text = "a https://b.c/d, e"
        val (range, href) = linkRanges(text).single()
        assertEquals(2, range.first)
        assertEquals("https://b.c/d", text.substring(range.first, range.last + 1))
        assertEquals("https://b.c/d", href)
    }

    @Test fun previewOnlyForPlainTextWithLinks() {
        val plain = Entry("5", "look https://a.b", false, 1, false)
        assertTrue(wantsPreview(plain))
        assertFalse(wantsPreview(plain.copy(encrypted = true)))
        assertFalse(wantsPreview(plain.copy(text = "no link")))
        assertFalse(wantsPreview(plain.copy(deleted = true)))
        assertFalse(wantsPreview(plain.copy(system = true)))
        assertFalse(wantsPreview(plain.copy(id = "local-1")))
    }

    @Test fun previewParsingKeepsOnlySafeParts() {
        val ok = linkPreviewFrom(JSONObject().put("url", "https://a.b").put("title", "T").put("image", "data:image/jpeg;base64,AAAA"))
        assertEquals("T", ok?.title)
        assertEquals("data:image/jpeg;base64,AAAA", ok?.image)
        assertEquals("", linkPreviewFrom(JSONObject().put("url", "https://a.b").put("title", "T").put("image", "https://tracker/x.png"))?.image)
        assertNull(linkPreviewFrom(JSONObject().put("url", "javascript:alert(1)").put("title", "T")))
        assertNull(linkPreviewFrom(JSONObject().put("url", "https://a.b")))
    }

    @Test fun reminderShowsUntilBothAreSavedAndSnoozesAWeek() {
        val none = AccountSecurity(verified = true, mail = true, recoveryCode = false, recoveryKey = false)
        val both = none.copy(recoveryCode = true, recoveryKey = true)
        val now = 1_000_000L
        assertTrue(RecoveryReminder.visible(none, 0, now))
        assertTrue(RecoveryReminder.visible(none.copy(recoveryCode = true), 0, now))
        assertTrue(RecoveryReminder.visible(none.copy(recoveryKey = true), 0, now))
        assertFalse(RecoveryReminder.visible(both, 0, now))
        assertFalse(RecoveryReminder.visible(null, 0, now))
        val until = RecoveryReminder.snoozedUntil(now)
        assertEquals(now + 7L * 24 * 3600 * 1000, until)
        assertFalse(RecoveryReminder.visible(none, until, now + 1))
        assertFalse(RecoveryReminder.visible(none, until, until - 1))
        assertTrue(RecoveryReminder.visible(none, until, until))
        // Per server and account.
        assertNotEquals(RecoveryReminder.key("https://a", "u1"), RecoveryReminder.key("https://a", "u2"))
        assertNotEquals(RecoveryReminder.key("https://a", "u1"), RecoveryReminder.key("https://b", "u1"))
    }

    @Test fun emailVerificationOnlyWhenMailWorks() {
        assertTrue(AccountSecurity(false, true, true, true).canVerify)
        assertFalse(AccountSecurity(false, false, true, true).canVerify)
        assertFalse(AccountSecurity(true, true, true, true).canVerify)
    }
}
