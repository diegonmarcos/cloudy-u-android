package app.sterna.core.data.mail

import app.sterna.core.data.db.OutboxAttachment
import app.sterna.core.jmap.model.EmailBodyPart

/**
 * #2064 step 9, T25 (design B.8 "Send", G6.1): a JMAP attachment no longer needs a link at attach time. A file attached
 * with no link (or on a measured trickle) is staged on the phone, copied into `files/outbox/<row>` when the send is
 * queued (the outbox's own durable directory, never the cache the system may clear), and uploaded by the outbox worker
 * right before `Email/set`. A failed upload throws: the row stays queued with its file, nothing is sent amputated. The
 * row and its directory go when the send completes, as for every send.
 */
object OutboxUploads {
    /**
     * The JMAP parts of a queued send, in order: a stored blob as it is, a staged file read with [read] and uploaded with
     * [upload]. Throws when a staged file cannot be read or uploaded.
     */
    suspend fun jmapParts(
        stored: List<OutboxAttachment>,
        read: (String) -> ByteArray?,
        upload: suspend (bytes: ByteArray, a: OutboxAttachment) -> EmailBodyPart,
    ): List<EmailBodyPart> = stored.map { a ->
        val path = a.path
        if (a.blobId == null && path != null) {
            val bytes = read(path) ?: error("Couldn't read the attachment ${a.name ?: path} to send it.")
            upload(bytes, a)
        } else {
            EmailBodyPart(
                blobId = a.blobId, type = a.type, size = a.size, name = a.name,
                disposition = a.disposition ?: "attachment", cid = a.cid,
            )
        }
    }

    /**
     * Whether the composer stages a JMAP attachment on the phone instead of uploading it now: always for IMAP and with
     * PGP on (as before); for JMAP when the measured link is a trickle (an upload would hold the composer for minutes).
     * With no link at all the upload fails and the composer stages it then ([ComposeViewModel]).
     */
    fun stageLocally(imap: Boolean, pgpOn: Boolean, link: LinkClass?): Boolean = imap || pgpOn || link == LinkClass.TRICKLE
}
