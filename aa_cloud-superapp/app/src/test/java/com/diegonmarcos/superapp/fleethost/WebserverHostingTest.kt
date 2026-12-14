package com.diegonmarcos.superapp.fleethost

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.diegonmarcos.superapp.core.FleetHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2109 the SuperApp hosts Cloud C3 Webserver by itself (FleetHost.Hub, BIND_AUTO_CREATE | BIND_IMPORTANT | BIND_ABOVE_CLIENT): bound at
 * the SuperApp's start, again when the Webserver is installed or updated, again when the binding dies (update, force-stop), and kept
 * through a killed Webserver process (BIND_AUTO_CREATE recreates it). The key is the Webserver's own (HostedServer.KEY).
 * Mutants: .github/workflows/webserver-hosting-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WebserverHostingTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val id get() = FleetHost.Hub.id(WebserverHosting.PKG, WebserverHosting.KEY)
    private val component get() = ComponentName(WebserverHosting.PKG, FleetHost.HostService::class.java.name)

    @After fun release() { FleetHost.Hub.release(ctx, WebserverHosting.PKG, WebserverHosting.KEY) }

    private fun installWebserver() {
        val pi = PackageInfo().apply { packageName = WebserverHosting.PKG; applicationInfo = ApplicationInfo().apply { packageName = WebserverHosting.PKG } }
        shadowOf(ctx.packageManager).installPackage(pi)
    }

    /** The bindings the SuperApp made to the Webserver's HostService, live (made and not unbound). */
    private fun liveWebserverBindings() = shadowOf(RuntimeEnvironment.getApplication()).boundServiceConnections

    @Test fun `the SuperApp's start binds the Webserver with the FleetHost flags`() {
        installWebserver()
        assertTrue(WebserverHosting.ensure(ctx))
        assertTrue(id in FleetHost.Hub.hosting())
        val b = liveWebserverBindings()
        assertEquals(1, b.size)
        val i = FleetHost.bindIntent(WebserverHosting.PKG, WebserverHosting.KEY)
        assertEquals(component, i.component)
        assertEquals(WebserverHosting.KEY, i.action)
        assertEquals(Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or Context.BIND_ABOVE_CLIENT,
            FleetHost.BIND_FLAGS and (Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or Context.BIND_ABOVE_CLIENT))
        assertTrue("idempotent: a live binding is kept, not doubled", WebserverHosting.ensure(ctx))
        assertEquals(1, liveWebserverBindings().size)
    }

    @Test fun `no Webserver installed, nothing is bound`() {
        assertFalse(WebserverHosting.ensure(ctx))
        assertFalse(id in FleetHost.Hub.hosting())
        assertTrue(liveWebserverBindings().isEmpty())
    }

    @Test fun `a Webserver install or update binds it again`() {
        installWebserver()
        // no live binding (the SuperApp started before the Webserver was installed, or the old binding went with the old code)
        assertTrue(WebserverHosting.onPackageEvent(ctx, Intent.ACTION_PACKAGE_REPLACED, WebserverHosting.PKG))
        assertTrue(id in FleetHost.Hub.hosting())
        FleetHost.Hub.release(ctx, WebserverHosting.PKG, WebserverHosting.KEY)
        assertTrue(WebserverHosting.onPackageEvent(ctx, Intent.ACTION_PACKAGE_ADDED, WebserverHosting.PKG))
        assertTrue(id in FleetHost.Hub.hosting())
        FleetHost.Hub.release(ctx, WebserverHosting.PKG, WebserverHosting.KEY)
        assertFalse("another package is not the Webserver", WebserverHosting.onPackageEvent(ctx, Intent.ACTION_PACKAGE_REPLACED, "com.diegonmarcos.cloudstore"))
        assertFalse("a removal binds nothing", WebserverHosting.onPackageEvent(ctx, Intent.ACTION_PACKAGE_REMOVED, WebserverHosting.PKG))
        assertFalse(id in FleetHost.Hub.hosting())
        // the receiver reads the package from the intent's data
        WebserverHosting.PackageReceiver().onReceive(ctx, Intent(Intent.ACTION_PACKAGE_REPLACED, android.net.Uri.parse("package:" + WebserverHosting.PKG)))
        assertTrue(id in FleetHost.Hub.hosting())
    }

    @Test fun `the SuperApp binds the Webserver again after a kill`() {
        installWebserver()
        assertTrue(WebserverHosting.ensure(ctx))
        val app = shadowOf(RuntimeEnvironment.getApplication())
        val first = app.boundServiceConnections.single()
        // the Webserver's process was killed: BIND_AUTO_CREATE keeps the binding (the system recreates the process), nothing is unbound
        first.onServiceDisconnected(component)
        assertTrue(id in FleetHost.Hub.hosting())
        assertTrue(app.unboundServiceConnections.isEmpty())
        // the binding died (the Webserver was force-stopped or updated): the hub lets the dead one go and binds again
        first.onBindingDied(component)
        assertTrue("bound again after the binding died", id in FleetHost.Hub.hosting())
        assertTrue(first in app.unboundServiceConnections)
        val again = app.boundServiceConnections.filter { it !== first && it !in app.unboundServiceConnections }
        assertEquals("one new live binding", 1, again.size)
    }

    @Test fun `the key and the package are the Webserver's own, and the SuperApp's start wires them`() {
        val src = listOf("../../ac_cloud-c3-webserver", "../ac_cloud-c3-webserver", "ac_cloud-c3-webserver").map {
            File(it, "src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/HostedServer.kt")
        }.first { it.exists() }.readText()
        assertTrue("HostedServer.KEY drifted from WebserverHosting.KEY", src.contains("const val KEY = \"${WebserverHosting.KEY}\""))
        assertTrue(src.contains("package com.diegonmarcos.cloudwebserver"))
        val app = listOf("src/main/java/com/diegonmarcos/superapp/App.kt", "app/src/main/java/com/diegonmarcos/superapp/App.kt").map(::File).first { it.exists() }.readText()
        assertTrue(app.contains("WebserverHosting.register(this)"))
        assertTrue(app.contains("WebserverHosting.ensure(this)"))
    }
}
