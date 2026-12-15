package com.diegonmarcos.superapp.fleethost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.diegonmarcos.superapp.core.FleetHost

/**
 * #2109 THE SUPERAPP HOSTS CLOUD C3 WEBSERVER. With the Webserver's Keep alive OFF (#2081, which also stopped the ADB Wireless debugging
 * trust prompt) nothing started its servers, and the phone refused the fleet's doors. Cloud Mail and Cloud Store ask the SuperApp to host
 * them (FleetHost.request, #2101); the Webserver has no running process to ask from, so the SuperApp binds it BY ITSELF: FleetHost.Hub
 * binds `com.diegonmarcos.cloudwebserver`/FleetHost.HostService with [KEY] and BIND_AUTO_CREATE | BIND_IMPORTANT | BIND_ABOVE_CLIENT
 * (fleet signature permission). The Webserver decides what the binding means (its HostedServer, #2125: effective ONLY with its Server
 * switch ON AND Keep alive ON, parent off = everything off, and then it asks this hub to let the binding go; ADB is never armed).
 *
 * When it binds: [ensure] at the SuperApp's process start (App.onCreate, main process), which also covers its own update (the
 * MY_PACKAGE_REPLACED receivers start the process) and boot; [register]'s receiver when the Webserver is installed or updated; and
 * FleetHost.Hub itself binds again when the binding dies (the package was replaced or force-stopped), while BIND_AUTO_CREATE recreates
 * a killed Webserver process. Guard: WebserverHostingTest.
 */
object WebserverHosting {
    const val PKG = "com.diegonmarcos.cloudwebserver"
    /** The Webserver's HostedServer.KEY (ac_cloud-c3-webserver): WebserverHostingTest reads that source and fails on any drift. */
    const val KEY = "webserver.serve"

    fun installed(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getApplicationInfo(PKG, 0); true }.getOrDefault(false)

    /** Bind the Webserver when it is installed (idempotent: a live binding is kept). True when a binding is live or was made. */
    fun ensure(ctx: Context): Boolean = installed(ctx) && runCatching { FleetHost.Hub.host(ctx, PKG, KEY) }.getOrDefault(false)

    /** A package event: the Webserver installed or replaced binds again; anything else is ignored. */
    fun onPackageEvent(ctx: Context, action: String?, pkg: String?): Boolean {
        if (pkg != PKG) return false
        if (action != Intent.ACTION_PACKAGE_ADDED && action != Intent.ACTION_PACKAGE_REPLACED) return false
        return ensure(ctx)
    }

    /** The package listener (dynamic: an app's own manifest receiver cannot hear another package's PACKAGE_REPLACED on API 26+). */
    class PackageReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching { onPackageEvent(context.applicationContext, intent.action, intent.data?.schemeSpecificPart) }
        }
    }

    /** App.onCreate (main process): listen for the Webserver's install / update for as long as the SuperApp's process lives. */
    fun register(ctx: Context) {
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(ctx.applicationContext, PackageReceiver(), IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }
}
