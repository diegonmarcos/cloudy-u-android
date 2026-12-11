package app.sterna.core.data.mail

import app.sterna.core.data.filter.SourceText
import app.sterna.core.jmap.model.Email
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #2078 the open path: the reader's snapshot reads in parallel, makes no network call, takes none of the sync locks, hands the core's
 * stored document and the mailbox memberships to the first frame, and stops waiting for a slow core document when a body is in hand.
 *
 * Planted defects that turn it red (test/mutations-2078.json): `readerSnapshot`'s core read wrapped in the projection lock
 * (`open-path-takes-projectlock`); the snapshot's reads in sequence again (`snapshot-sequential`); the detached core read outside the
 * no-network tripwire (`snapshot-core-read-network-allowed`); the memberships not put in the snapshot (`snapshot-memberships-dropped`).
 */
class OpenPath2078Test {
    @Before fun begin() = OpenTrace.clear()
    @After fun end() = OpenTrace.clear()

    private open class Port(
        val bodyDelay: Long = 0, val coreDelay: Long = 0, val headerDelay: Long = 0,
        val doc: CoreReaderDoc? = null, val body: MessageBody? = null, val members: Set<String>? = null,
    ) : LocalReaderPort {
        var networkRefusals = 0
        override suspend fun decrypted(accountId: String, emailId: String): MessageBody? = null
        override suspend fun storedBody(accountId: String, emailId: String): MessageBody? { delay(bodyDelay); probe("body"); return body }
        override suspend fun header(accountId: String, emailId: String): Email? { delay(headerDelay); probe("header"); return Email(id = emailId, mailboxId = "inbox") }
        override suspend fun storedCoreDoc(accountId: String, emailId: String): CoreReaderDoc? { delay(coreDelay); probe("core"); return doc }
        override suspend fun snoozedUntil(accountId: String, emailId: String): Long? = null
        override suspend fun memberships(accountId: String, emailId: String): Set<String>? = members

        /** A server call from any read of the snapshot: refused by the tripwire (counted); the read itself still answers, so the test sees what it returns. */
        private suspend fun probe(what: String) {
            try { NoNetwork.check(what) } catch (e: NetworkOnOpenPathException) { networkRefusals++ }
        }
    }

    private val doc = CoreReaderDoc(emailId = "m1", kind = "html", fragment = "<p>x</p>", text = "x", remoteImages = false, encodingProblem = false)

    @Test fun `no read of the snapshot is free to reach a server, the core read included`() = runTest {
        val port = Port(doc = doc)
        LocalReaderStore(port, StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        // header, body and core document each tried a call and each was refused by the tripwire (the detached core read carries it too).
        assertEquals(3, port.networkRefusals)
    }

    @Test fun `a miss with a stored core document carries the document and the memberships`() = runTest {
        val snap = LocalReaderStore(Port(doc = doc, members = setOf("inbox", "lbl")), StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertTrue(snap is ReaderSnapshot.Miss)
        assertEquals(doc, snap.coreDoc)
        assertEquals(setOf("inbox", "lbl"), snap.memberships)
    }

    @Test fun `the reads run in parallel, so the snapshot costs the slowest read and not their sum`() = runTest {
        val port = Port(bodyDelay = 100, headerDelay = 100, coreDelay = 100, doc = doc)
        LocalReaderStore(port, StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertTrue("took ${testScheduler.currentTime} ms of virtual time", testScheduler.currentTime <= 100)
    }

    @Test fun `a slow core document is not waited for when a body is in hand, and the trace says so`() = runTest {
        OpenTrace.begin("m1")
        val body = MessageBody(Email(id = "m1", mailboxId = "inbox"), emptyMap())
        val snap = LocalReaderStore(Port(coreDelay = 5_000, doc = doc, body = body), StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertTrue(snap is ReaderSnapshot.Hit)
        assertNull("the document is chosen once, before the paint: none this time", snap.coreDoc)
        assertTrue("past the deadline, not at the core's pace: ${testScheduler.currentTime}", testScheduler.currentTime < 1_000)
        assertNotNull(OpenTrace.lineOf("m1")!!.steps["core-doc-timeout"])
    }

    @Test fun `with no body at all the core document is awaited, it is the only source`() = runTest {
        val snap = LocalReaderStore(Port(coreDelay = 5_000, doc = doc), StandardTestDispatcher(testScheduler)).snapshot("acc", "m1")
        assertEquals(doc, snap.coreDoc)
    }

    @Test fun `nothing the first frame reads takes a sync lock`() {
        val repo = SourceText.read("core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt")
        val reads = listOf(
            "suspend fun readerSnapshot(", "suspend fun coreReaderStored(", "suspend fun cachedMessage(", "suspend fun snoozedUntil(", "suspend fun cachedEmail(",
            "suspend fun localMailboxMembership(", "private val localReaderPort = object : LocalReaderPort {",
        ).map { SourceText.functionSource(repo, it) }
        for (body in reads) {
            val code = SourceText.codeLines(body).joinToString("\n")
            for (lock in listOf("projectLock", "syncSerial", "queueDrain", "replayLocks", "syncMailCoreSerial")) {
                assertFalse("the first frame's read takes $lock:\n${body.take(200)}", lock in code)
            }
        }
        val engine = SourceText.read("core/data/src/main/kotlin/app/sterna/core/data/mail/RustMailCore.kt")
        val reader = SourceText.codeLines(SourceText.functionSource(engine, "suspend fun reader(")).joinToString("\n")
        assertFalse("the engine's reader takes the engine mutex", "mutex" in reader)
        val store = SourceText.codeLines(SourceText.read("core/data/src/main/kotlin/app/sterna/core/data/mail/LocalReaderStore.kt")).joinToString("\n")
        assertTrue("the snapshot runs under the no-network tripwire", "withContext(io + NoNetwork)" in store && "CoroutineScope(SupervisorJob() + io + NoNetwork)" in store)
        assertTrue("the snapshot reads the memberships", "port.memberships(accountId, emailId)" in store)
    }
}
