package app.sterna.core.data.mail

import app.sterna.core.data.db.FetchQueueEntity
import app.sterna.core.data.db.MailboxEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2077 local-database-first. Each test states the mutation that turns it red and runs that mutant in the test itself, so a
 * green run proves both that the shipped behaviour holds and that the assertion can fail.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalFirst2077Test {
    private fun count(name: String?, role: String?) =
        CoreMailboxCount(local = 40, primaryLocal = 40, unread = 3, serverTotal = 50, complete = true, gapsFound = 0, name = name, role = role, serverUnread = 4)

    // ---- an offline drawer has folders --------------------------------------------------------------------------------------

    /** What the drawer is handed when Room's folder table is empty and the phone is offline: the store's folders. */
    private fun offlineDrawer(rows: (String, Map<String, CoreMailboxCount>, List<String>) -> List<MailboxEntity>): List<String> =
        rows("acc", mapOf("i" to count("Inbox", "inbox"), "a" to count("Archive", "archive"), "r" to count("Receipts", null)), listOf("i", "x")).map { it.name }

    @Test fun `an offline drawer with an empty Room table lists the folders of the store`() {
        val names = offlineDrawer(FolderListFallback::rows)
        assertEquals(listOf("Inbox", "Archive", "Receipts", "x").toSet(), names.toSet())
    }

    @Test fun `mutation - a fallback that returns nothing leaves the offline drawer empty and the test goes red`() {
        val mutant: (String, Map<String, CoreMailboxCount>, List<String>) -> List<MailboxEntity> = { _, _, _ -> emptyList() }
        assertTrue("the mutant is caught", offlineDrawer(mutant).toSet() != setOf("Inbox", "Archive", "Receipts", "x"))
    }

    // ---- the monitor shows its fields ---------------------------------------------------------------------------------------

    private fun filledHub(clock: () -> Long): SyncMonitorHub {
        val hub = SyncMonitorHub(clock)
        hub.checkStarted()
        hub.checkFinished(CheckOutcome.Ok(2))
        hub.queueDepth(7)
        hub.downloadStarted("body", 10_000)
        hub.downloadProgress(2_500)
        hub.error("download body e1", "timeout")
        hub.pause()
        return hub
    }

    private fun fieldsShown(s: SyncMonitorState): Boolean =
        s.lastCheckMs == 1_000L && s.lastCheckOk == true && s.queueDepth == 7 && s.current?.doneBytes == 2_500L &&
            s.current?.totalBytes == 10_000L && s.errors.singleOrNull()?.message == "timeout" && s.paused && s.checks == 1L && s.online

    @Test fun `the monitor state carries last check, queue depth, current progress, errors and the pause flag`() {
        val hub = filledHub { 1_000L }
        assertTrue(fieldsShown(hub.state.value))
        hub.resume()
        assertFalse(hub.state.value.paused)
        hub.downloadFinished(10_000)
        val done = hub.state.value
        assertEquals(null, done.current)
        assertEquals(1_000L, done.lastFetchMs)
        assertEquals(1L, done.itemsDone)
        assertTrue("speed over the window", done.speedBytesPerSec > 0)
    }

    @Test fun `offline is reported by the check and cleared by the next one`() {
        val hub = SyncMonitorHub { 5L }
        hub.checkFinished(CheckOutcome.Offline)
        assertFalse(hub.state.value.online)
        assertEquals("offline", hub.state.value.lastCheckNote)
        hub.checkFinished(CheckOutcome.Ok(1))
        assertTrue(hub.state.value.online)
    }

    @Test fun `mutation - a hub that forgets the last check time is caught by the fields predicate`() {
        val s = filledHub { 1_000L }.state.value
        assertFalse(fieldsShown(s.copy(lastCheckMs = null)))
        assertFalse(fieldsShown(s.copy(queueDepth = 0)))
        assertFalse(fieldsShown(s.copy(current = null)))
        assertFalse(fieldsShown(s.copy(errors = emptyList())))
    }

    @Test fun `an error repeating every second renews its line and the list stays bounded`() {
        var t = 0L
        val hub = SyncMonitorHub { t++ }
        repeat(500) { hub.error("check", "no route") }
        assertEquals(1, hub.state.value.errors.size)
        repeat(200) { hub.error("check", "e$it") }
        assertEquals(SyncMonitorHub.MAX_ERRORS, hub.state.value.errors.size)
    }

    @Test fun `the speed meter forgets what left its window`() {
        var t = 0L
        val m = SpeedMeter(windowMs = 1_000, now = { t })
        m.add(5_000)
        assertEquals(5_000L, m.bytesPerSec())
        t = 2_000
        assertEquals(0L, m.bytesPerSec())
    }

    // ---- the queue and the folder/body counts ---------------------------------------------------------------------------------

    private fun row(email: String, attempts: Int = 0, error: String? = null) =
        FetchQueueEntity("a", email, "", FetchQueueEntity.KIND_BODY, null, null, null, null, 100, 1, attempts, error)

    @Test fun `queue rows carry state and per-item progress`() {
        val cur = CurrentDownload("body", 25, 100)
        val key = LocalStoreStatus.queueKey("a", "e1", "")
        val downloading = LocalStoreStatus.queueItem(row("e1"), cur, key)
        assertEquals("DOWNLOADING", downloading.state)
        assertEquals(0.25f, downloading.progress, 0.001f)
        assertEquals("QUEUED", LocalStoreStatus.queueItem(row("e2"), cur, key).state)
        assertEquals("FAILED", LocalStoreStatus.queueItem(row("e3", 2, "timeout"), cur, key).state)
    }

    @Test fun `the account status counts messages, unread, bodies and folders from the two local stores`() {
        val room = listOf(MailboxEntity("a", "i", "Inbox", "inbox", null, 0, 9, 1))
        val st = LocalStoreStatus.account(
            "a", "me", room,
            mapOf("i" to count("Inbox", "inbox"), "r" to count("Receipts", null)),
            mapOf("i" to 30, "r" to 5),
        )
        assertEquals(2, st.folderCount) // Room's Inbox plus the folder only the core knows
        assertEquals(80, st.messages)
        assertEquals(35, st.bodies)
        assertEquals(3, st.folders.first { it.id == "i" }.unread)
        assertEquals(50, st.folders.first { it.id == "i" }.serverTotal)
    }

    // ---- the 1 s check ------------------------------------------------------------------------------------------------------

    private fun TestScope.ticks(intervalMs: Long, paused: Boolean = false, body: suspend () -> Unit = {}): Int {
        var n = 0
        val hub = SyncMonitorHub { testScheduler.currentTime }
        if (paused) hub.pause()
        val job = OneSecondChecker(this, hub, intervalMs, check = { n++; body(); CheckOutcome.Ok(1) }).start()
        testScheduler.advanceTimeBy(5_500)
        testScheduler.runCurrent()
        job.cancel()
        return n
    }

    @Test fun `the check runs every second, six times in five and a half seconds, paused or not`() = runTest {
        assertEquals(6, ticks(OneSecondChecker.INTERVAL_MS))
        assertEquals("pause stops the downloads, never the check", 6, ticks(OneSecondChecker.INTERVAL_MS, paused = true))
        assertEquals(1_000L, OneSecondChecker.INTERVAL_MS)
    }

    @Test fun `mutation - a two second checker is caught`() = runTest {
        assertTrue(ticks(2_000) != 6)
    }

    @Test fun `a check slower than the clock never delays the next tick, it is skipped`() = runTest {
        val n = ticks(OneSecondChecker.INTERVAL_MS) { delay(2_500) }
        assertTrue("two or three checks ran, not six queued behind each other: $n", n in 2..3)
    }

    // ---- no network on the open paths ---------------------------------------------------------------------------------------

    private val repo: String by lazy { DaoQuerySource.mailSource("MailRepository") }

    private fun fn(src: String, name: String): String =
        src.substringAfter("fun $name(").substringBefore("\n    }\n")

    /** The source of the open paths: none of them reaches a server call. */
    private fun opensWithoutNetwork(src: String): Boolean = listOf("projectLocal", "projectLocalAll", "localDbStatus", "observeQueueItems", "seedMailboxesFromStore")
        .all { name ->
            val b = fn(src, name)
            listOf("connect(", "client.", "fetchSession", "jmapAuth(", "credentials(").none { it in b }
        }

    @Test fun `the open paths of the list, expansion, drawer, queue and status never reach the network`() {
        assertTrue(opensWithoutNetwork(repo))
        assertTrue("projectLocal runs under the NoNetwork tripwire", "Dispatchers.IO + NoNetwork" in fn(repo, "projectLocal"))
        assertTrue("localDbStatus runs under the NoNetwork tripwire", "Dispatchers.IO + NoNetwork" in fn(repo, "localDbStatus"))
    }

    @Test fun `mutation - a network call added to the drawer fill or the projection is caught`() {
        assertFalse(opensWithoutNetwork(repo.replace("suspend fun projectLocalAll(accountId: String): Int {", "suspend fun projectLocalAll(accountId: String): Int {\n        client.fetchSession(\"\", null)")))
        assertFalse(opensWithoutNetwork(repo.replace("suspend fun seedMailboxesFromStore(accountId: String) {", "suspend fun seedMailboxesFromStore(accountId: String) {\n        connect(x)")))
    }

    @Test fun `a server call under the tripwire throws at once instead of waiting`() = runTest {
        var reached = false
        val r = runCatching { withContext(NoNetwork) { NoNetwork.check("fetch"); reached = true } }
        assertTrue(r.exceptionOrNull() is NetworkOnOpenPathException)
        assertFalse(reached)
    }

    // ---- every sync path persists folders and checks run on the 1 s clock, in every state -----------------------------------

    @Test fun `the new-mail check never goes through a gate that skips it in the background or on a metered link`() {
        val check = fn(repo, "checkNewMail")
        assertFalse("no battery/metered/foreground gate", listOf("prefetchConditions", "batterySaver", "unmetered", "isForeground").any { it in check })
        assertTrue("offline is reported, not thrown", "CheckOutcome.Offline" in check)
    }

    @Test fun `every download in the queue reports its progress and respects pause`() {
        val drain = fn(repo, "drainFetchQueue")
        assertTrue("monitor.paused" in drain && "monitor.downloadStarted" in drain && "monitor.downloadFinished" in drain)
    }
}
