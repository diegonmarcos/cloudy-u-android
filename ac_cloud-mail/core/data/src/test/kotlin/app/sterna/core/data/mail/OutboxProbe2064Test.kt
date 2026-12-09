package app.sterna.core.data.mail

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2064 step 9, T26 (design B.8 "Send"): an interrupted send found on the server by its Message-ID is completed, never
 * sent again; one not found is queued again; the Message-ID is minted once at enqueue and travels with the send.
 *
 * Planted defects that turn it red: a found send queued again (a duplicate to every recipient); the retry sending
 * without asking first; a Message-ID minted per attempt (the probe could never find it).
 */
class OutboxProbe2064Test {
    @Test fun `found is completed and not resent, not found is queued again`() = runBlocking {
        var completed = 0; var requeued = 0
        assertEquals(MailRepository.SendProbe.FOUND, OutboxProbe.settle(true, { completed++ }, { requeued++ }))
        assertEquals(1 to 0, completed to requeued)
        assertEquals(MailRepository.SendProbe.NOT_FOUND, OutboxProbe.settle(false, { completed++ }, { requeued++ }))
        assertEquals(1 to 1, completed to requeued)
    }

    @Test fun `the Message-ID is the row's, minted at enqueue, sent with the message, asked before a retry`() {
        val repo = File("src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        assertEquals("minted once, at enqueue", 1, Regex("messageId = newMessageId\\(credentials.username\\),\\n\\s+draftEmailId = replaceableDraftId").findAll(repo).count())
        assertTrue("the send carries the row's Message-ID", repo.contains("                messageId = item.messageId,\n"))
        val retry = repo.substringAfter("suspend fun retryOutbox(id: Long) {").substringBefore("outboxDao.update(")
        assertTrue("a retry of an interrupted send asks the server first",
            retry.contains("if (item.state == OutboxState.INTERRUPTED && probeInterrupted(item) == SendProbe.FOUND) return"))
        val flush = repo.substringAfter("suspend fun flushReadQueue(credentials: AccountCredentials): Int {").substringBefore("var sent = 0")
        assertTrue("every sync pass settles interrupted sends", flush.contains("probeInterruptedSends(credentials)"))
    }
}
