package app.bliss.mobile

internal const val MAX_ATTACHMENTS = 30

data class PendingAttachment(val file: Document, val caption: String = "")

// Keep the first file in the normal draft so single-file send, retry and reply use the same path.
internal val Draft.attachments: List<PendingAttachment>
    get() = listOfNotNull(file?.let { PendingAttachment(it, text) }) + remaining

internal fun Draft.withAttachments(items: List<PendingAttachment>): Draft {
    if (items.size > MAX_ATTACHMENTS) throw MessagingError("Choose up to 30 attachments.")
    if (items.size > 1 && items.any { !it.file.visual || it.file.once || it.file.kind != null })
        throw MessagingError("Choose regular photos and videos for a batch.")
    val first = items.firstOrNull()
    return copy(file = first?.file, text = first?.caption.orEmpty(), remaining = items.drop(1),
        unconfirmed = unconfirmed?.takeIf { pending -> items.any { it.file === pending } })
}

internal fun Draft.appendMedia(files: List<Document>): Draft {
    if (card != null || files.any { !it.visual || it.once || it.size == 0L })
        throw MessagingError("Choose supported photos or videos.")
    return withAttachments(attachments + files.mapIndexed { index, doc ->
        PendingAttachment(doc, if (file == null && index == 0) text else "")
    })
}

internal fun Draft.afterAcknowledgement(): Draft? =
    if (remaining.isEmpty()) null else withAttachments(remaining).copy(sentCount = sentCount + 1)

internal val Draft.readyToUpload get() = unconfirmed == null && attachments.all { validCaption(it.caption) }

internal fun Draft.withCaption(target: Document, value: String): Draft {
    if (target.once || target === unconfirmed) return this
    return withAttachments(attachments.map { if (it.file === target) it.copy(caption = value) else it })
}
