package app.sterna.core.data.mail

import app.sterna.core.data.db.OutboxAttachment
import app.sterna.core.data.db.OutboxAttachments
import app.sterna.core.jmap.model.EmailBodyPart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2064 step 9, T25 (design B.8 "Send", G6.1): a JMAP attachment attached with no link is staged on the phone and the
 * queued send uploads it right before Email/set; a blob uploaded earlier goes as it is; an unreadable file or a failed
 * upload stops the send with the row and its file kept, never an amputated message.
 *
 * Planted defects that turn it red (test/mutations-2064.json): the staged file sent without an upload (no blob, the
 * attachment lost: `staged-file-sent-blobless`); a trickle uploading at attach time (`trickle-uploads-at-attach`).
 */
class OutboxUploads2064Test {
    @get:Rule val temp = TemporaryFolder()

    private fun staged(name: String, bytes: ByteArray): OutboxAttachment {
        val f = temp.newFile(name).apply { writeBytes(bytes) }
        return OutboxAttachment(kind = OutboxAttachments.KIND_IMAP_FILE, path = f.path, type = "application/pdf", name = name, size = bytes.size.toLong())
    }

    @Test fun `a staged file is uploaded right before the send, a stored blob goes as it is, order kept`() = runBlocking {
        val a = staged("a.pdf", byteArrayOf(1, 2, 3))
        val blob = OutboxAttachment(kind = OutboxAttachments.KIND_JMAP_BLOB, blobId = "B-old", type = "image/png", name = "b.png", size = 9)
        val uploaded = mutableListOf<ByteArray>()
        val parts = OutboxUploads.jmapParts(listOf(a, blob), read = { File(it).readBytes() }) { bytes, att ->
            uploaded += bytes
            EmailBodyPart(blobId = "B-new", type = att.type, size = bytes.size.toLong(), name = att.name, disposition = "attachment")
        }
        assertEquals(listOf("B-new", "B-old"), parts.map { it.blobId })
        assertEquals(1, uploaded.size)
        assertTrue(uploaded.single().contentEquals(byteArrayOf(1, 2, 3)))
        assertTrue("every part the send references is a blob", parts.all { it.blobId != null })
    }

    @Test fun `an unreadable file or a failed upload stops the send and keeps the file`() = runBlocking {
        val a = staged("c.pdf", byteArrayOf(7))
        var uploads = 0
        try {
            OutboxUploads.jmapParts(listOf(a.copy(path = File(temp.root, "gone.pdf").path)), read = { p -> File(p).takeIf { it.isFile }?.readBytes() }) { _, _ ->
                uploads++; EmailBodyPart(blobId = "x")
            }
            fail("an unreadable attachment must stop the send")
        } catch (e: IllegalStateException) {
            assertEquals(0, uploads)
        }
        try {
            OutboxUploads.jmapParts(listOf(a), read = { File(it).readBytes() }) { _, _ -> throw java.io.IOException("no link") }
            fail("a failed upload must stop the send")
        } catch (e: java.io.IOException) {
            assertTrue("the staged file is kept for the next attempt", File(a.path!!).isFile)
        }
    }

    @Test fun `JMAP stages on the phone on a measured trickle, IMAP and PGP always, a good link uploads now`() {
        assertTrue(OutboxUploads.stageLocally(imap = false, pgpOn = false, link = LinkClass.TRICKLE))
        assertFalse(OutboxUploads.stageLocally(imap = false, pgpOn = false, link = LinkClass.NORMAL))
        assertFalse("never measured: try the upload, stage if it fails", OutboxUploads.stageLocally(imap = false, pgpOn = false, link = null))
        assertTrue(OutboxUploads.stageLocally(imap = true, pgpOn = false, link = LinkClass.FAST))
        assertTrue(OutboxUploads.stageLocally(imap = false, pgpOn = true, link = LinkClass.FAST))
    }

    @Test fun `the JMAP send uploads staged files before Email-set and the composer stages when the upload has no link`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        val delivery = repo.substringAfter("private suspend fun performDelivery(").substringBefore("val ctx = connect(credentials)\n        val recipients = to.map")
        assertTrue("the JMAP parts come from OutboxUploads", delivery.contains("val attachments = OutboxUploads.jmapParts("))
        val compose = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/main/kotlin/app/sterna/ui/compose/ComposeViewModel.kt") }.first { it.isFile }.readText()
        assertTrue("no link at attach time stages the file", compose.contains("if (app.sterna.ui.message.ReaderBodyState.waitsForLink(t)) stageOnPhone() else throw t"))
    }
}
