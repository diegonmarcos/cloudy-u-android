package com.diegonmarcos.cloudwebserver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** #2156 the Stop button of the card the SuperApp shows (HostedServer.publishOnce): not exported, reached only by this app's own PendingIntent. */
class HostActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HostedServer.ACTION_STOP) return
        val app = context.applicationContext ?: context
        val pending = goAsync()
        Thread { try { HostedServer.stop(app) } finally { pending.finish() } }.start()
    }
}
