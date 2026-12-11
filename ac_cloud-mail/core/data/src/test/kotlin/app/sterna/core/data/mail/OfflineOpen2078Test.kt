package app.sterna.core.data.mail

import app.sterna.core.jmap.model.Email
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * #2078 airplane mode: the network seam fails (every server call throws), and the open path, the tag/label path and the folder drawer
 * still complete with the local data: a downloaded message opens from the store, its tags and memberships are in the snapshot, the drawer
 * lists the folders from the local rows, whatever the folder seed or the unread aggregate meets.
 */
class OfflineOpen2078Test {
    private class OfflinePort(val body: MessageBody?) : LocalReaderPort {
        override suspend fun decrypted(accountId: String, emailId: String): MessageBody? = null
        override suspend fun storedBody(accountId: String, emailId: String): MessageBody? = body
        override suspend fun header(accountId: String, emailId: String) = Email(id = emailId, mailboxId = "inbox")
        override suspend fun storedCoreDoc(accountId: String, emailId: String) =
            CoreReaderDoc(emailId, "html", "<p>x</p>", "x", remoteImages = false, encodingProblem = false)
        override suspend fun snoozedUntil(accountId: String, emailId: String): Long? = null
        override suspend fun memberships(accountId: String, emailId: String): Set<String>? = setOf("inbox", "lbl")
    }

    @Test fun `a downloaded message opens from the store with its tags while every server call fails`() = runTest {
        val body = MessageBody(Email(id = "m1", mailboxId = "inbox"), emptyMap())
        val snap = LocalReaderStore(OfflinePort(body), StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertTrue(snap is ReaderSnapshot.Hit)
        assertEquals(setOf("inbox", "lbl"), snap.memberships)
        assertNotNull(snap.coreDoc)
        // A message with no Room body still opens from the core's stored document.
        val miss = LocalReaderStore(OfflinePort(null), StandardTestDispatcher(testScheduler)).snapshot("acc", "m2")
        assertNotNull(miss.coreDoc)
        assertEquals(setOf("inbox", "lbl"), miss.memberships)
    }

    @Test fun `the folder drawer lists the folders offline even when the seed and the aggregate fail`() = runTest {
        val dir = MailboxDirectory<String, String>(
            scope = backgroundScope,
            rows = { flowOf(listOf("Inbox", "Sent")) },
            unreadAll = flow { throw IOException("airplane mode") },
            merge = { rows, _ -> rows },
            seed = { throw IOException("airplane mode") },
        )
        val first = withTimeoutOrNull(1_000) { dir.observe("a").first() }
        assertEquals(listOf("Inbox", "Sent"), first)
    }

    @Test fun `the tag chips' names arrive offline while the aggregate never answers`() = runTest {
        val dir = MailboxDirectory<String, String>(backgroundScope, { flowOf(listOf("Receipts")) }, flow { awaitCancellation() }, { r, _ -> r })
        assertEquals(listOf("Receipts"), withTimeoutOrNull(1_000) { dir.observe("a").first() })
    }
}
