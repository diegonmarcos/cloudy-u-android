package com.diegonmarcos.cloudwebserver

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2109 the Webserver hosted by the SuperApp (FleetHost, Keep alive OFF): the SuperApp's binding of this app's HostService brings the
 * servers up when the Server switch is ON and leaves them down when it is OFF, never arms ADB, and a binding made again after the old
 * one went (the process was killed, the app was updated) brings them up again. The Notify card says serving / starting.
 * Mutants: .github/workflows/webserver-hosting-mutation.yml (each leg must turn one named test here red).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HostedServerTest {
    @org.junit.Before fun installDevice() { com.diegonmarcos.cloudwebserver.device = com.diegonmarcos.cloudwebserver.AndroidDevice }   // #2490 the app does this

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private class Recorder : HostedServer.Engine {
        var starts = 0
        override fun start(ctx: Context): Boolean { starts++; return true }
    }

    private lateinit var rec: Recorder

    @Before fun setUp() {
        rec = Recorder()
        HostedServer.engine = rec
        HostedServer.exec = { it.run() }
        HostedServer.install()
    }

    @After fun tearDown() {
        FleetHost.onHosted = { _, _ -> }
        FleetHost.onReleased = { _, _ -> }
    }

    /** This app's power.json, as the Rust crate writes it (build.json::power.store); null = never written (the defaults). */
    private fun power(server: Boolean?, keepAlive: Boolean = true) {
        val f = File(ctx.getExternalFilesDir(null), "power.json")
        if (server == null) { f.delete(); return }
        f.parentFile?.mkdirs()
        f.writeText("""{"server":$server,"keep_alive":$keepAlive}""")
    }

    private fun service() = Robolectric.buildService(FleetHost.HostService::class.java).create().get()
    private fun bindIntent() = Intent(HostedServer.KEY)

    @Test fun `the SuperApp's binding brings the servers up when Server and Keep alive are ON`() {
        power(server = true, keepAlive = true)
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals("Server ON: the servers are started once", 1, rec.starts)
        assertTrue(HostedServer.hosted)
        assertTrue(HostedServer.started)
        svc.onUnbind(bindIntent())
        assertFalse(HostedServer.hosted)
        assertEquals("the binding's end starts nothing", 1, rec.starts)
    }

    @Test fun `Server never set counts as ON, the declared default`() {
        power(server = null)
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals(1, rec.starts)
        svc.onUnbind(bindIntent())
    }

    @Test fun `bind with Server OFF means nothing starts`() {
        power(server = false, keepAlive = false)
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals("Server OFF: nothing is started", 0, rec.starts)
        assertTrue("the hosting is still known (the card says Server is OFF)", HostedServer.hosted)
        assertFalse(HostedServer.started)
        val app = shadowOf(RuntimeEnvironment.getApplication())
        assertNull("no service is started (no keep-alive service, no ADB keeper)", app.nextStartedService)
        assertTrue("no notification", shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
        svc.onUnbind(bindIntent())
        assertEquals("the binding's end starts nothing either", 0, rec.starts)
    }

    @Test fun `another key is not this app's hosting`() {
        power(server = true)
        assertFalse(HostedServer.onHosted(ctx, "mail.push"))
        assertEquals(0, rec.starts)
    }

    @Test fun `2125 bind with Server ON and Keep alive OFF means nothing starts and the binding is let go`() {
        power(server = true, keepAlive = false)
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals("Keep alive OFF: parent off, nothing starts", 0, rec.starts)
        assertFalse(HostedServer.started)
        assertNull("no service is started", shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
        svc.onUnbind(bindIntent())
        assertEquals(0, rec.starts)
    }

    @Test fun `2125 control - Server OFF with Keep alive ON also starts nothing`() {
        power(server = false, keepAlive = true)
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals(0, rec.starts)
        svc.onUnbind(bindIntent())
    }

    @Test fun `bind with Server ON and Keep alive ON means HTTP only and no ADB`() {
        // The ADB keep-alive (its own store) OFF, as the owner set it in #2081; Wireless debugging off.
        power(server = true, keepAlive = true)
        ctx.getSharedPreferences("wd_keepalive", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).commit()
        ctx.getSharedPreferences("adb_shell", Context.MODE_PRIVATE).edit().putBoolean("auto_arm", false).commit()
        Settings.Global.putInt(ctx.contentResolver, "adb_wifi_enabled", 0)
        val app = shadowOf(RuntimeEnvironment.getApplication())
        val svc = service()
        svc.onBind(bindIntent())
        assertEquals(1, rec.starts)
        assertFalse("the ADB keep-alive stays OFF", ctx.getSharedPreferences("wd_keepalive", Context.MODE_PRIVATE).getBoolean("enabled", false))
        assertFalse("the ChannelAutoArm gate stays OFF", ctx.getSharedPreferences("adb_shell", Context.MODE_PRIVATE).getBoolean("auto_arm", false))
        assertEquals("Wireless debugging is not turned on", 0, Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0))
        // #2118 the ONE ADB gate (ChannelAutoArm: Server ON AND Keep alive ON) says OFF after the bind, in the build that links it (ADB owner)
        runCatching { Class.forName("com.diegonmarcos.superapp.adbdebug.ChannelAutoArm") }.getOrNull()?.let { c ->
            val gate = c.getField("INSTANCE").get(null)
            assertEquals("the ADB gate stays OFF with Keep alive OFF", false, c.getMethod("enabled", Context::class.java).invoke(gate, ctx))
        }
        assertNull("no service is started (no keep-alive service, no ADB keeper)", app.nextStartedService)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        assertTrue("no notification (no pairing prompt, no card of this app)", shadowOf(nm).allNotifications.isEmpty())
        // the source names none of the ADB machinery: no ChannelAutoArm, keeper, owner side, readiness, channel ops or service start
        val src = listOf("src/main/java/com/diegonmarcos/cloudwebserver/HostedServer.kt", "app/src/main/java/com/diegonmarcos/cloudwebserver/HostedServer.kt")
            .map(::File).first { it.exists() }.readText().lines().filterNot { it.trimStart().let { l -> l.startsWith("*") || l.startsWith("/*") || l.startsWith("//") } }.joinToString("\n")
        for (bad in listOf("ChannelAutoArm", "WirelessDebugKeeper", "AdbOwnerSide", "AdbReadiness", "ChannelOps", "adbdebug", "EmbeddedAdb",
                "KeepAliveStarter", "startForegroundService", "startService", "adb_wifi", "door")) {
            assertFalse("HostedServer.kt must not reach $bad", src.contains(bad))
        }
        // the core's hosted entry binds the HTTP servers and, since #2156 (the binding IS the keep-alive, no foreground service), runs the SSH door
        // supervisor once (it only exists while Server AND Keep alive are ON); nothing of ADB, nothing of the power switches
        val lib = listOf("../../../../core/src/lib.rs", "../../../core/src/lib.rs").map(::File).first { it.exists() }.readText()
        val entry = lib.substringAfter("fn Java_com_diegonmarcos_cloudwebserver_HostedServer_nativeHostStart(").substringBefore("\n}\n")
        assertTrue("the hosted entry starts the servers", entry.contains("start_servers()"))
        for (bad in listOf("power::", "adb", "Adb", "keep_alive", "KeepAlive")) {
            assertFalse("the core's hosted entry must not reach $bad", entry.contains(bad))
        }
        assertTrue("the SSH door supervisor runs once from the hosted entry", entry.contains("door::sync(false, false)"))
        svc.onUnbind(bindIntent())
    }

    @Test fun `a binding made again after a kill brings the servers up again`() {
        power(server = true)
        val first = service()
        first.onBind(bindIntent())
        assertEquals(1, rec.starts)
        // the process was killed or the app updated: the old binding is gone; the SuperApp's FleetHost.Hub binds again and the system
        // creates the HostService anew
        first.onUnbind(bindIntent())
        first.onDestroy()
        val second = service()
        second.onBind(bindIntent())
        assertEquals("the new binding started the servers again", 2, rec.starts)
        assertTrue(HostedServer.hosted)
        second.onUnbind(bindIntent())
    }

    @Test fun `the Notify card says serving or starting while hosted, every declared field kept`() {
        val now = 10_000_000L
        val serving = HostedServer.card("p", now, hosted = true, serverOn = true, up = true, ports = "Ports 8002 up · 8024 up", mesh = "mesh up", clients = 2, startedAt = now - 65_000)!!
        assertTrue(serving.running)
        assertEquals("serving", serving.state)
        val keys = serving.fields.map { it.key }.toSet()
        assertTrue("every declared WebServer field: $keys", keys.containsAll(BackgroundCards.spec(BackgroundCards.WEBSERVER).fields))
        assertEquals("serving", serving.fields.first { it.key == BackgroundCards.Webserver.STATE }.value)
        assertTrue(serving.lines().any { it.contains("Hosted by Cloud SuperApp") })
        assertEquals("#2156 Stop and Open stay on the card under Cloud SuperApp", listOf("stop", "open"), HostedServer.statusCardActions())
        val starting = HostedServer.card("p", now, hosted = true, serverOn = true, up = false, ports = "Ports 8002 down", mesh = "mesh up", clients = null, startedAt = now)!!
        assertTrue(starting.running)
        assertEquals("starting", starting.state)
        assertTrue(starting.fields.first { it.key == BackgroundCards.Webserver.STATE }.value.startsWith("starting"))
        // #2156 one compact dots line (the Status field), green for up, red for anything else, grey only when a service was not read yet
        val svcLines = mapOf("Server" to "up", "Pages" to "up", "Api" to "up", "Sshd" to "down: no banner", "Adb-shell" to "down: no echo round trip")
        val withSvc = HostedServer.card("p", now, hosted = true, serverOn = true, up = true, ports = "", mesh = "", clients = null, startedAt = now, services = svcLines)!!
        val dots = withSvc.fields.first { it.key == BackgroundCards.Webserver.STATUS }.value
        assertEquals(3, dots.split(BackgroundCards.Webserver.DOT_UP).size - 1)
        assertEquals(2, dots.split(BackgroundCards.Webserver.DOT_DOWN).size - 1)
        assertEquals("one line, not five", 0, withSvc.fields.count { it.key in BackgroundCards.Webserver.SERVICES })
        assertEquals("a service not read yet is grey, never a made-up status", 5, serving.fields.first { it.key == BackgroundCards.Webserver.STATUS }.value.split(BackgroundCards.Webserver.DOT_UNKNOWN).size - 1)
        val off = HostedServer.card("p", now, hosted = true, serverOn = false, up = false, ports = "", mesh = "", clients = null, startedAt = 0)!!
        assertFalse(off.running)
        assertEquals("stopped", off.state)
        assertNull("not hosted: the keep-alive service's own card answers", HostedServer.card("p", now, false, true, true, "", "", null, 0))
    }
}
