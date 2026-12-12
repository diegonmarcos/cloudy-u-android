package com.diegonmarcos.superapp.core

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.util.Log

/**
 * #2101 THE KEEP-ALIVE WITHOUT A NOTIFICATION. Cloud Mail (its push watcher) and Cloud Store (its download / install engine, its
 * torrents) post no notification of their own: Android draws a card for every foreground service, whatever the channel (a NONE or
 * MIN channel is raised to LOW by NotificationManagerService for a foreground-service notification), so they run no foreground
 * service at all. Instead the SuperApp, whose process is held at foreground level (its notification listener, its own badges),
 * BINDS a service in their process: a bound process gets its client's priority (OomAdjuster: a service's process takes the
 * binding client's process state), so the app is neither frozen nor cut off the network, and the SuperApp's card is the only one.
 *
 *  - App side: [request] (work starts) and [release] (work ends) name a [key] ("mail.push", "store.batch", "store.torrent"); the
 *    request is an explicit broadcast to the hub's [Receiver], guarded both ways by the fleet's signature permission
 *    ([BackgroundApps.PERMISSION]). [onHosted] / [onReleased] run in the app when the hub's binding arrives or goes ([HostService]).
 *  - Hub side ([Hub], the SuperApp only): binds `<pkg>/`[HostService] with action [key] and [BIND_FLAGS], keeps the set across its own
 *    restarts ([Hub.restore] at process start), and unbinds on [release]. A hosted process that dies is recreated by the binding.
 *  - No SuperApp (not installed, never started): [request] returns false and the app falls back (Mail: the periodic sync; Store:
 *    downloads while its UI is open and WorkManager for queued items). Still no notification of its own.
 *
 * Guard: FleetHostTest (Robolectric), 1_cicd/src/scripts/cloud-android-no-own-notify-guard.py.
 */
object FleetHost {
    const val ACTION_HOST = "com.diegonmarcos.fleet.action.HOST_KEEPALIVE"
    const val ACTION_RELEASE = "com.diegonmarcos.fleet.action.RELEASE_KEEPALIVE"
    const val X_PKG = "fleet.host.pkg"
    const val X_KEY = "fleet.host.key"
    private const val TAG = "FleetHost"

    /** BIND_AUTO_CREATE keeps (and recreates) the process, BIND_IMPORTANT passes the client's foreground level, BIND_ABOVE_CLIENT
     *  ranks the hosted app at least as high as the SuperApp itself. */
    const val BIND_FLAGS = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or Context.BIND_ABOVE_CLIENT

    /** The SuperApp is installed (the only package that hosts). */
    fun hubInstalled(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getApplicationInfo(BackgroundApps.HUB_PACKAGE, 0); true }.getOrDefault(false)

    /** Keys the hub binds right now in THIS process (the [HostService] got the binding). */
    private val hosted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun isHosted(key: String): Boolean = key in hosted

    /** Set by the app: what runs when the hub's binding for a key arrives ([onHosted]) or goes ([onReleased]). */
    @Volatile var onHosted: (Context, String) -> Unit = { _, _ -> }
    @Volatile var onReleased: (Context, String) -> Unit = { _, _ -> }

    /** Ask the hub to hold this process for [key]. False = no hub: the caller's fallback carries the work. Never throws. */
    fun request(ctx: Context, key: String): Boolean = send(ctx, ACTION_HOST, key)

    /** The work behind [key] ended: the hub lets the binding go. */
    fun release(ctx: Context, key: String) { send(ctx, ACTION_RELEASE, key) }

    private fun send(ctx: Context, action: String, key: String): Boolean = runCatching {
        if (ctx.packageName == BackgroundApps.HUB_PACKAGE) return false   // the hub never hosts itself
        if (!hubInstalled(ctx)) return false
        val i = Intent(action).setPackage(BackgroundApps.HUB_PACKAGE).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(X_PKG, ctx.packageName).putExtra(X_KEY, key)
        ctx.sendBroadcast(i, BackgroundApps.PERMISSION)
        true
    }.onFailure { Log.w(TAG, "$action $key: ${it.javaClass.simpleName}") }.getOrDefault(false)

    /** The intent the hub binds: this library's [HostService] in [pkg], the [key] as its action (one binding per key). */
    fun bindIntent(pkg: String, key: String): Intent = Intent(key).setComponent(ComponentName(pkg, HostService::class.java.name))

    /**
     * The service the hub binds in every fleet app that links this library (exported, android:permission = the fleet signature
     * permission). It does no work: its binding is what keeps the process at the hub's level. Never a foreground service.
     */
    class HostService : Service() {
        private val binder = Binder()
        override fun onBind(intent: Intent?): IBinder {
            val key = intent?.action.orEmpty()
            if (key.isNotEmpty() && hosted.add(key)) runCatching { onHosted(applicationContext, key) }
            return binder
        }
        override fun onUnbind(intent: Intent?): Boolean {
            val key = intent?.action.orEmpty()
            if (key.isNotEmpty() && hosted.remove(key)) runCatching { onReleased(applicationContext, key) }
            return false
        }
    }

    // ── hub side (the SuperApp) ──────────────────────────────────────────

    object Hub {
        private const val PREFS = "fleet_host"
        private const val KEY_SET = "hosted"
        private val conns = java.util.concurrent.ConcurrentHashMap<String, ServiceConnection>()

        /** "pkg|key", the persisted id of one hosting. */
        fun id(pkg: String, key: String) = "$pkg|$key"

        fun hosting(): Set<String> = conns.keys.toSet()

        /** Called when a hosted process dies (the binding is kept and recreates it); the hub's card of it is the app's to refresh. */
        @Volatile var onLost: (Context, String) -> Unit = { _, _ -> }

        fun host(ctx: Context, pkg: String, key: String): Boolean {
            if (pkg.isBlank() || key.isBlank() || pkg == ctx.packageName) return false
            val app = ctx.applicationContext
            val id = id(pkg, key)
            persist(app) { it + id }
            if (conns.containsKey(id)) return true
            val c = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}
                override fun onServiceDisconnected(name: ComponentName?) { runCatching { onLost(app, pkg) } }
                override fun onBindingDied(name: ComponentName?) {
                    // the package was updated or removed: bind again (a removed package fails and is forgotten)
                    runCatching { app.unbindService(this) }
                    conns.remove(id)
                    if (!host(app, pkg, key)) persist(app) { it - id }
                }
                override fun onNullBinding(name: ComponentName?) {}
            }
            val ok = runCatching { app.bindService(bindIntent(pkg, key), c, BIND_FLAGS) }
                .onFailure { Log.w(TAG, "bind $id: ${it.javaClass.simpleName}") }.getOrDefault(false)
            if (ok) conns[id] = c else { runCatching { app.unbindService(c) }; persist(app) { it - id } }
            return ok
        }

        fun release(ctx: Context, pkg: String, key: String) {
            val app = ctx.applicationContext
            val id = id(pkg, key)
            persist(app) { it - id }
            conns.remove(id)?.let { runCatching { app.unbindService(it) } }
        }

        /** At the hub's process start: bind again every hosting that was live when it stopped. */
        fun restore(ctx: Context) {
            val app = ctx.applicationContext
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_SET, emptySet()).orEmpty().forEach {
                val pkg = it.substringBefore('|'); val key = it.substringAfter('|', "")
                host(app, pkg, key)
            }
        }

        private fun persist(app: Context, change: (Set<String>) -> Set<String>) {
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            p.edit().putStringSet(KEY_SET, change(p.getStringSet(KEY_SET, emptySet()).orEmpty().toSet())).apply()
        }
    }

    /** The hub's door, declared in the SuperApp manifest only (exported, android:permission = [BackgroundApps.PERMISSION]). */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching {
                val pkg = intent.getStringExtra(X_PKG).orEmpty()
                val key = intent.getStringExtra(X_KEY).orEmpty()
                when (intent.action) {
                    ACTION_HOST -> Hub.host(context, pkg, key)
                    ACTION_RELEASE -> Hub.release(context, pkg, key)
                }
            }
        }
    }
}
