package com.diegonmarcos.superapp.core

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2101 FleetHost: the keep-alive without a notification. An app asks the SuperApp to host it (an explicit, permission-guarded
 * broadcast), the hub binds the app's HostService with BIND_AUTO_CREATE | BIND_IMPORTANT | BIND_ABOVE_CLIENT and keeps the hosting
 * across its own restarts, the app hears the binding (onHosted / onReleased), and without a SuperApp the request says so (the fallback).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FleetHostTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @After fun reset() { FleetHost.onHosted = { _, _ -> }; FleetHost.onReleased = { _, _ -> } }

    private fun installHub() {
        val pi = PackageInfo().apply { packageName = BackgroundApps.HUB_PACKAGE; applicationInfo = ApplicationInfo().apply { packageName = BackgroundApps.HUB_PACKAGE } }
        shadowOf(ctx.packageManager).installPackage(pi)
    }

    @Test fun withoutTheSuperAppTheRequestFailsAndSendsNothing_theFallback() {
        assertFalse(FleetHost.request(ctx, "mail.push"))
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.none { it.action == FleetHost.ACTION_HOST })
    }

    @Test fun withTheSuperAppTheRequestIsAnExplicitGuardedBroadcast() {
        installHub()
        assertTrue(FleetHost.request(ctx, "mail.push"))
        val i = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.single { it.action == FleetHost.ACTION_HOST }
        assertEquals(BackgroundApps.HUB_PACKAGE, i.`package`)
        assertEquals(ctx.packageName, i.getStringExtra(FleetHost.X_PKG))
        assertEquals("mail.push", i.getStringExtra(FleetHost.X_KEY))
        FleetHost.release(ctx, "mail.push")
        assertEquals(1, shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.count { it.action == FleetHost.ACTION_RELEASE })
    }

    @Test fun theBindFlagsKeepTheHostedProcessAtTheHubsLevel() {
        assertEquals(Context.BIND_AUTO_CREATE, FleetHost.BIND_FLAGS and Context.BIND_AUTO_CREATE)
        assertEquals(Context.BIND_IMPORTANT, FleetHost.BIND_FLAGS and Context.BIND_IMPORTANT)
        assertEquals(Context.BIND_ABOVE_CLIENT, FleetHost.BIND_FLAGS and Context.BIND_ABOVE_CLIENT)
        val i = FleetHost.bindIntent("com.diegonmarcos.cloudstore", "store.batch")
        assertEquals(ComponentName("com.diegonmarcos.cloudstore", FleetHost.HostService::class.java.name), i.component)
        assertEquals("store.batch", i.action)
    }

    @Test fun theHubBindsPersistsReleasesAndRestores() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(FleetHost.Hub.host(ctx, "com.diegonmarcos.comms.mail", "mail.push"))
        assertTrue(FleetHost.Hub.id("com.diegonmarcos.comms.mail", "mail.push") in FleetHost.Hub.hosting())
        val bound = shadowOf(app).boundServiceConnections
        assertEquals(1, bound.size)
        assertFalse("the hub never hosts itself", FleetHost.Hub.host(ctx, ctx.packageName, "x"))
        FleetHost.Hub.release(ctx, "com.diegonmarcos.comms.mail", "mail.push")
        assertTrue(FleetHost.Hub.hosting().isEmpty())
        assertTrue(shadowOf(app).unboundServiceConnections.isNotEmpty())
        // a hosting live when the hub's process stopped is bound again at its next start
        FleetHost.Hub.host(ctx, "com.diegonmarcos.cloudstore", "store.batch")
        FleetHost.Hub.release(ctx, "com.diegonmarcos.cloudstore", "store.batch")
        ctx.getSharedPreferences("fleet_host", Context.MODE_PRIVATE).edit().putStringSet("hosted", setOf("com.diegonmarcos.cloudstore|store.batch")).commit()
        FleetHost.Hub.restore(ctx)
        assertTrue(FleetHost.Hub.id("com.diegonmarcos.cloudstore", "store.batch") in FleetHost.Hub.hosting())
        FleetHost.Hub.release(ctx, "com.diegonmarcos.cloudstore", "store.batch")
    }

    @Test fun theHubsReceiverHostsAndReleases() {
        val r = FleetHost.Receiver()
        r.onReceive(ctx, Intent(FleetHost.ACTION_HOST).putExtra(FleetHost.X_PKG, "com.diegonmarcos.cloudstore").putExtra(FleetHost.X_KEY, "store.torrent"))
        assertTrue(FleetHost.Hub.id("com.diegonmarcos.cloudstore", "store.torrent") in FleetHost.Hub.hosting())
        r.onReceive(ctx, Intent(FleetHost.ACTION_RELEASE).putExtra(FleetHost.X_PKG, "com.diegonmarcos.cloudstore").putExtra(FleetHost.X_KEY, "store.torrent"))
        assertFalse(FleetHost.Hub.id("com.diegonmarcos.cloudstore", "store.torrent") in FleetHost.Hub.hosting())
    }

    @Test fun theHostedAppHearsTheBindingComeAndGo() {
        val seen = mutableListOf<String>()
        FleetHost.onHosted = { _, k -> seen += "+$k" }
        FleetHost.onReleased = { _, k -> seen += "-$k" }
        val svc = Robolectric.buildService(FleetHost.HostService::class.java).create().get()
        val i = Intent("mail.push")
        svc.onBind(i)
        assertTrue(FleetHost.isHosted("mail.push"))
        svc.onUnbind(i)
        assertFalse(FleetHost.isHosted("mail.push"))
        assertEquals(listOf("+mail.push", "-mail.push"), seen)
    }
}
