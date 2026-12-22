package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class AttachmentQueueTest {
    private val photo = Document(null, "photo.png", "image/png", 10)
    private val video = Document(null, "clip.mp4", "video/mp4", 12)
    private val batch = Draft("first", "reply").appendMedia(listOf(photo, video))

    @Test fun reorderKeepsEachCaptionWithItsFile() {
        val reversed = batch.withAttachments(listOf(PendingAttachment(video, "second"), batch.attachments.first()))
        assertSame(video, reversed.file)
        assertEquals("second", reversed.text)
        val next = reversed.afterAcknowledgement()!!
        assertEquals("first", next.text)
        assertEquals("reply", next.reply)
        assertSame(photo, next.file)
        assertNull(next.afterAcknowledgement())
    }

    @Test fun partialFailureLeavesOnlyTheUnsentTail() {
        val tail = batch.appendMedia(listOf(photo)).afterAcknowledgement()!!
        assertEquals(listOf(video, photo), tail.attachments.map { it.file })
        assertEquals("", tail.text)
        assertEquals(1, tail.sentCount)
    }

    @Test fun uncertaintySurvivesReorderingUntilTheFileIsRemoved() {
        val blocked = batch.copy(unconfirmed = photo).withAttachments(batch.attachments.reversed())
        assertFalse(blocked.readyToUpload)
        assertFalse(blocked.withAttachments(blocked.attachments.takeLast(1)).readyToUpload)
        assertTrue(blocked.withAttachments(blocked.attachments.take(1)).readyToUpload)
    }

    @Test fun validatesAllCaptionsBeforeFirstUpload() {
        val good = batch.withAttachments(listOf(batch.attachments.first(), PendingAttachment(video, "😀".repeat(512))))
        assertTrue(good.readyToUpload)
        assertFalse(good.withAttachments(good.attachments + PendingAttachment(photo, "😀".repeat(513))).readyToUpload)
        assertFalse(good.withAttachments(good.attachments + PendingAttachment(photo, "a\u0000b")).readyToUpload)
    }

    @Test fun captionUpdatesTargetTheSelectedFileAndProtectUncertainDelivery() {
        val edited = batch.withCaption(video, "clip").withCaption(photo, "photo")
        assertEquals("photo", edited.text)
        assertEquals("clip", edited.afterAcknowledgement()!!.text)
        val uncertain = edited.copy(unconfirmed = photo)
        assertSame(uncertain, uncertain.withCaption(photo, "changed"))
    }

    @Test fun limitAppliesAcrossPickerVisits() {
        val full = batch.appendMedia(List(28) { photo })
        assertEquals(30, full.attachments.size)
        assertThrows(MessagingError::class.java) { full.appendMedia(listOf(video)) }
    }

    @Test fun disallowsViewOnceAndInvalidFilesInBatches() {
        val once = Document(null, "once.png", "image/png", 1, once = true)
        assertThrows(MessagingError::class.java) { Draft(file = once).appendMedia(listOf(video)) }
        for (file in listOf(once, Document(null, "empty", "image/png", 0), Document(null, "text", "text/plain", 12))) {
            assertThrows(MessagingError::class.java) { batch.appendMedia(listOf(file)) }
        }
    }
}
