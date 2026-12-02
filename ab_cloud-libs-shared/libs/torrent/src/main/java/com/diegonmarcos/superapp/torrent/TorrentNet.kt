package com.diegonmarcos.superapp.torrent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.io.File

/**
 * #2039 THE NETWORK RULE of the torrent engine. A BitTorrent session moves gigabytes in both directions, so it may run on ONE kind
 * of network only: the active network is up, has internet and is NOT_METERED. Everything else (mobile data, a metered Wi-Fi or a
 * phone hotspot, no network, a network the phone cannot describe) is not [UNMETERED] and the engine closes its session there.
 */
enum class NetClass { UNMETERED, METERED, NONE }

object TorrentNet {
    /**
     * Pure. [hasNetwork] an active network exists; [internet] it has NET_CAPABILITY_INTERNET; [notMetered] it has
     * NET_CAPABILITY_NOT_METERED; [activeMetered] is ConnectivityManager.isActiveNetworkMetered. Both readings must agree that the
     * network is free before it counts as unmetered: a doubt is metered.
     */
    fun classify(hasNetwork: Boolean, internet: Boolean, notMetered: Boolean, activeMetered: Boolean): NetClass = when {
        !hasNetwork || !internet -> NetClass.NONE
        notMetered && !activeMetered -> NetClass.UNMETERED
        else -> NetClass.METERED
    }

    /** The phone's active network right now. Anything that cannot be read is [NetClass.METERED] (fail closed), never unmetered. */
    fun read(ctx: Context): NetClass = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return NetClass.METERED
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        classify(
            hasNetwork = caps != null,
            internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            notMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true,
            activeMetered = cm.isActiveNetworkMetered,
        )
    }.getOrDefault(NetClass.METERED)
}

/**
 * #2039 the bytes the BitTorrent session has moved, counted by the engine from the session's own counters and kept across launches.
 * [down] / [up] moved while the network was unmetered. [otherDown] / [otherUp] moved while it was not: the session is closed there,
 * so this is what crossed between the network changing and the engine noticing (it is shown, never hidden; it should stay near 0).
 */
data class ByteTotals(val down: Long = 0L, val up: Long = 0L, val otherDown: Long = 0L, val otherUp: Long = 0L, /** when counting began (epoch ms), 0 = nothing counted yet */ val since: Long = 0L) {
    val totalDown: Long get() = down + otherDown
    val totalUp: Long get() = up + otherUp
}

interface ByteLedger {
    fun load(): ByteTotals
    fun save(t: ByteTotals)
}

class MemoryLedger : ByteLedger {
    private var t = ByteTotals()
    override fun load() = t
    override fun save(t: ByteTotals) { this.t = t }
}

/** One small JSON file in the app's private storage. An unreadable file is zero, never a crash. */
class FileByteLedger(private val file: File) : ByteLedger {
    override fun load(): ByteTotals = runCatching {
        val o = JSONObject(file.readText())
        ByteTotals(o.optLong("down"), o.optLong("up"), o.optLong("other_down"), o.optLong("other_up"), o.optLong("since"))
    }.getOrDefault(ByteTotals())

    override fun save(t: ByteTotals) {
        val s = JSONObject().put("down", t.down).put("up", t.up).put("other_down", t.otherDown).put("other_up", t.otherUp).put("since", t.since).toString()
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(s)
        if (!tmp.renameTo(file)) { file.writeText(s); tmp.delete() }
    }
}
