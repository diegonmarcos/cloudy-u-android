package com.diegonmarcos.cloudwebserver

import android.app.Application

/**
 * #2081 the webserver's process start. The ADB owner wiring (the one keep-alive switch behind every implicit ADB trigger) used to run
 * only in MainActivity.onCreate, so a process started by a shell-broker call from another app, a background keeper tick, the keeper
 * service or boot read the gate's legacy store (which could still say ON) and re-armed Wireless debugging: the Wi-Fi trust prompt with
 * every keep-alive OFF. Installing here covers every process; MainActivity's call stays (idempotent).
 */
class WebserverApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide.install(this)
        // #2101 real liveness on the fleet door (`background/card`): the keep-alive service's own state and card, never a guess
        // #2109 while the SuperApp hosts this app (FleetHost, Keep alive OFF) and the keep-alive service does not run, the hosted card answers
        com.diegonmarcos.superapp.devtools.BackgroundStatus.producer = { ctx ->
            val now = System.currentTimeMillis()
            (if (!KeepAliveService.running) HostedServer.statusCard(ctx, now) else null) ?: KeepAliveService.statusCard(ctx.packageName, now)
        }
        // #2109 the SuperApp binds this app's FleetHost HostService to keep its servers up without Keep alive: Server ON starts them, never ADB
        HostedServer.install()
    }
}
