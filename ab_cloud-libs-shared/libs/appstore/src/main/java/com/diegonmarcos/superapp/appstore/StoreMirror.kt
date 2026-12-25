package com.diegonmarcos.superapp.appstore

import android.content.Context
import android.net.Uri
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * #2383 reports this Store host's queue state to Cloud C3 Webserver (its `.storemirror` provider), which serves it on the mesh without
 * waking the Store. Off the caller's thread, latest state wins; no Webserver installed, or an old one, is silently nothing.
 */
object StoreMirror {
    private const val URI = "content://com.diegonmarcos.cloudwebserver.storemirror"
    private val latest = AtomicReference<String?>(null)
    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "store-mirror").apply { isDaemon = true } }

    fun publish(ctx: Context, state: String) {
        val app = ctx.applicationContext
        if (latest.getAndSet(state) != null) return // one send is queued already: it takes this state
        sender.execute {
            val s = latest.getAndSet(null) ?: return@execute
            runCatching { app.contentResolver.call(Uri.parse(URI), "put", s, null) }
        }
    }
}
