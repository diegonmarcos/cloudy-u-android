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
        // libs:core's log and crash upload needs the fleet bearer on the public path (else 401)
        runCatching { com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot.start(this) }
        device = AndroidDevice   // #2490 what the shared pages (web module) draw on
        com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide.install(this)
        // #2101 real liveness on the fleet door (`background/card`): the keep-alive service's own state and card, never a guess
        // #2109 while the SuperApp hosts this app (FleetHost, Keep alive OFF) and the keep-alive service does not run, the hosted card answers
        // #2125 the door reads the real service lines on every ask (Server, Pages, Api, Sshd, Adb-shell), and when Android's card shows
        // older ones it is posted again, so Notify > Cards and the notification centre never disagree
        com.diegonmarcos.superapp.devtools.BackgroundStatus.producer = { ctx -> KeepAliveService.statusCard(ctx.packageName, System.currentTimeMillis())
            .let { own ->
                if (own.running) {
                    val svc = ServiceStatus.read(ctx)
                    KeepAliveService.refresh(svc)
                    own.copy(fields = ServiceStatus.merge(own.fields.map { it.key to it.value }, svc)
                        .map { com.diegonmarcos.superapp.devtools.BackgroundStatus.Field(it.first, it.second) })
                } else HostedServer.statusCard(ctx, own.generated) ?: own
            } }
        // #2156 the Stop button of the card under Cloud SuperApp, sent over the door's `act`
        com.diegonmarcos.superapp.devtools.BackgroundStatus.actor = { ctx, id -> if (id == "stop") { HostedServer.stop(ctx); true } else false }
        // #2109 the SuperApp binds this app's FleetHost HostService to keep its servers up without Keep alive: Server ON starts them, never ADB
        HostedServer.install()
    }
}
