package app.sterna.push

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1828 the two crashes of 2026-11-20 (build 6a800dacf5fd), pinned at the source:
 *  - ForegroundServiceDidNotStartInTimeException: every startForegroundService must be answered with startForeground,
 *    including a start that reaches an already-running PushService (only onStartCommand runs then);
 *  - the :crash process (libs:crash's screen) ran SternaApplication.onCreate, whose AppContainer needs WorkManager,
 *    which androidx.startup never initialises outside the main process.
 */
class PushStartAndCrashProcessTest {

    private fun src(rel: String): String =
        listOf("src/main/kotlin/app/sterna/$rel", "app/src/main/kotlin/app/sterna/$rel").map(::File).first { it.exists() }.readText()

    private fun body(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        val end = text.indexOf("\n    override fun ", start + signature.length).let { if (it < 0) text.length else it }
        return text.substring(start, end)
    }

    private val service by lazy { src("push/PushService.kt") }

    /** #2101 the #1828 crash cannot recur: there is no startForegroundService left to answer (the SuperApp hosts push, FleetHost). */
    @Test fun `#2101 no start of push is a foreground start, and a refused plain start with no host falls back`() {
        assertFalse(service.contains("startForegroundService"))
        assertFalse(service.contains("startForeground("))
        assertFalse(service.contains("startKeepAlive("))
        val start = service.substring(service.indexOf("fun start(context: Context, userInitiated: Boolean)"))
        assertTrue(start.contains("FleetHost.request(context, HOST_KEY)"))
        assertTrue("no host and no start throws, the caller's #98 catch schedules the periodic fetch", start.contains("if (!hosted && !started) throw"))
    }

    @Test fun `onCreate publishes the card before the WorkManager re-schedule, and keeps both`() {
        val create = body(service, "override fun onCreate()")
        val pub = create.indexOf("publish(null)")
        assertTrue(pub >= 0)
        assertTrue("the new-mail channel first", create.indexOf("Notifications.ensureChannels(this)") in 0 until pub)
        assertTrue("the #1768 schedule is kept, after", create.indexOf("OfflineSyncWorker.ensureScheduled(this, hasPush = true)") > pub)
    }

    @Test fun `the Stop action ends push before any reconnect and lets the host go`() {
        val cmd = body(service, "override fun onStartCommand(")
        val stop = cmd.indexOf("ACTION_STOP")
        assertTrue(stop in 0 until cmd.indexOf("scope.launch { reconnectAll("))
        assertTrue(cmd.substring(stop).substringBefore("return START_NOT_STICKY").contains("FleetHost.release(this, HOST_KEY)"))
    }

    @Test fun `the crash screen's process builds nothing`() {
        val app = src("SternaApplication.kt")
        val create = app.substring(app.indexOf("override fun onCreate()"))
        val guard = create.indexOf("if (com.diegonmarcos.superapp.crash.CrashReports.isCrashProcess()) return")
        assertTrue(guard >= 0)
        assertTrue("before AppContainer and every WorkManager user", guard < create.indexOf("container = AppContainer(this)"))
        assertTrue(guard < create.indexOf("Updater.start(this)"))
        assertTrue(guard < create.indexOf("OfflineSyncWorker.ensureScheduled"))
    }
}
