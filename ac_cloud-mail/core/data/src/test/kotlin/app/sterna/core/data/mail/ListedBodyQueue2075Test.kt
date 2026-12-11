package app.sterna.core.data.mail

import app.sterna.core.data.db.FetchQueueEntity
import app.sterna.core.jmap.model.Email
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2075: the open path never touches the network, and a listed message has its body queued (persisted, newest first,
 * bounded) so the reader finds it on the phone. Source lints follow the repo's pattern (no Room on the JVM).
 */
class ListedBodyQueue2075Test {
    private val header = Email(id = "m1", subject = "s", mailboxId = "inbox")

    private class NetPort : LocalReaderPort {
        var calls = 0
        override suspend fun decrypted(accountId: String, emailId: String): MessageBody? = null
        override suspend fun storedBody(accountId: String, emailId: String): MessageBody? { calls++; NoNetwork.check("body"); return null }
        override suspend fun header(accountId: String, emailId: String) = Email(id = emailId, mailboxId = "inbox")
        override suspend fun storedCoreDoc(accountId: String, emailId: String): CoreReaderDoc? = null
        override suspend fun snoozedUntil(accountId: String, emailId: String): Long? = null
    }

    @Test fun `an open whose body is absent answers a Miss with the header and never reaches a server`() = runTest {
        val snap = LocalReaderStore(NetPort(), StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertTrue(snap is ReaderSnapshot.Miss)
        assertEquals("m1", snap.header?.id)
    }

    @Test fun `a listed message's body row is a persisted BODY row, newest first by createdMs`() {
        val src = source("core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt")
        val enqueue = src.substringAfter("private suspend fun enqueueListedBodies(").substringBefore("private suspend fun prefetchOtherFolderBodies(")
        assertTrue("inbox only", "!= \"inbox\") return" in enqueue)
        assertTrue("bounded", "LISTED_BODY_QUEUE_MAX" in enqueue)
        assertTrue("newest first: ids come newest first and createdMs ascends", "now + i" in enqueue)
        assertTrue("persisted via the DAO", "dao.enqueueFetch(listedBodyRow(" in enqueue)
        assertTrue("triggered by every list sync chunk's pass", "enqueueListedBodies(credentials, mailboxId)" in src.substringAfter("private fun requestBodyPrefetch(").substringBefore("private suspend fun prefetchInboxBodies"))
        assertTrue("other folders raw, no key import", "bodyPrefetchPort(credentials, mailboxId, raw = true)" in src)
    }

    @Test fun `the queue is a Room table, so it survives a restart, and the drain reads it back`() {
        val row = FetchQueueEntity("a", "m", "", FetchQueueEntity.KIND_BODY, null, null, null, null, 0, 1L, 0, null)
        assertEquals("BODY", row.kind)
        val db = source("core/data/src/main/kotlin/app/sterna/core/data/db/SternaDatabase.kt")
        assertTrue("FetchQueueEntity::class" in db)
        val dao = source("core/data/src/main/kotlin/app/sterna/core/data/db/LocalReads.kt")
        // #2078: the persisted enqueue keeps a queued row's age and attempts and only raises its priority (it was an @Upsert that reset both).
        assertTrue("fetch_queue survives: the enqueue is a persisted insert that keeps the queued row", "suspend fun insertFetchIgnoring(" in dao && "suspend fun LocalReadsDao.enqueueFetch(" in dao)
        assertTrue("visible queue depth", "observeQueueDepth(): Flow<Int>" in dao)
        val repo = source("core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt")
        assertTrue("drain starts from the table", "dao.queuedFetches(FETCH_QUEUE_BATCH)" in repo)
    }

    private fun source(relative: String): String {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, relative).isFile }
        return File(root, relative).readText()
    }
}
