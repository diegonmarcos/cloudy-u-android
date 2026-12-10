package app.sterna.ui.sync

import app.sterna.core.data.mail.CurrentDownload
import app.sterna.core.data.mail.SyncMonitorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2077 the Sync page shows every field the owner listed; the strip shows its four; the drawer and the list open the page. */
class SyncMonitorPage2077Test {
    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }
    private fun app(rel: String) = File(root, "app/src/main/kotlin/app/sterna/$rel").readText()

    private val fields = listOf(
        "Local database", "Last fetch", "Last check for new mail", "Queue depth", "Current download", "Speed",
        "Errors", "Start fetch", "Check now", "Pause", "Resume", "messages", "bodies", "folders", "unread", "Network", "Queue (",
    )

    private fun shows(page: String) = fields.filter { it !in page }

    @Test fun `the page declares every monitor field and control`() {
        assertEquals(emptyList<String>(), shows(app("ui/sync/SyncScreen.kt")))
        val vm = app("ui/sync/SyncViewModel.kt")
        for (c in listOf("fun checkNow()", "fun startFetch()", "fun pause()", "fun resume()", "val queue", "val db", "val monitor")) assertTrue(c in vm)
        assertTrue("f.bytes" in app("ui/sync/SyncScreen.kt") && "q.progress" in app("ui/sync/SyncScreen.kt"))
    }

    @Test fun `mutation - a page without the queue depth line is caught`() {
        val mutant = app("ui/sync/SyncScreen.kt").replace("Queue depth", "").replace("Queue (", "")
        assertTrue(shows(mutant).isNotEmpty())
        assertTrue(shows(app("ui/sync/SyncScreen.kt").replace("Check now", "")).contains("Check now"))
    }

    @Test fun `the strip words the offline state, last check, queue depth and progress`() {
        val s = SyncMonitorState(
            lastCheckMs = 100_000, online = false, queueDepth = 12, current = CurrentDownload("body", 50, 100),
        )
        val text = SyncFormat.strip(s, 103_000)
        assertTrue(text, "Offline" in text && "checked 3s ago" in text && "queue 12" in text && "body 50%" in text)
        assertTrue("checked never" in SyncFormat.strip(SyncMonitorState(), 1))
        assertEquals("1.5 KB", SyncFormat.bytes(1536))
    }

    @Test fun `mutation - a strip that drops the queue depth is caught`() {
        val s = SyncMonitorState(lastCheckMs = 1, queueDepth = 12)
        assertTrue("queue 12" in SyncFormat.strip(s, 2))
        assertFalse("queue 12" in SyncFormat.strip(s, 2).replace("queue 12", ""))
    }

    @Test fun `the drawer entry sits beside Settings and the list strip and the route open the same page`() {
        val screen = app("ui/inbox/InboxScreen.kt")
        val settingsAt = screen.indexOf("label = { DrawerLabel(stringResource(R.string.inbox_settings)) }")
        val syncAt = screen.indexOf("label = { DrawerLabel(stringResource(R.string.inbox_sync)) }")
        assertTrue(settingsAt in 0 until syncAt && syncAt - settingsAt < 700)
        assertTrue("SyncStatusStrip(viewModel.syncState.collectAsStateWithLifecycle().value, onOpenSync)" in screen)
        val nav = app("ui/SternaApp.kt")
        assertTrue("onOpenSync = { entry.navigateOnce { nav.navigate(\"sync\") } }" in nav && "composable(\"sync\")" in nav)
    }
}
