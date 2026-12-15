package com.diegonmarcos.cloudwebserver

import android.content.Context
import com.diegonmarcos.cloudwebserver.ui.AdbLive
import com.diegonmarcos.cloudwebserver.ui.HomeModel
import com.diegonmarcos.cloudwebserver.ui.Lights
import com.diegonmarcos.superapp.core.BackgroundCards
import org.json.JSONObject

/**
 * #2124 THE WEBSERVER CARD'S SERVICE LINES: one line per service (Server, Pages, Api, Sshd, Adb-shell) with its REAL status, the same
 * rows the Home Summary draws ([HomeModel.summaryRows]: the server's own probes, the health route, the sshd bind state, the ADB
 * server's answer and an echo round trip), never a proxy. Android's notification (the keep-alive card) and Notify > Cards > Background
 * (the fleet door) both call [fields], so the two show the same text. [read] is blocking (loopback HTTP): call it off the main thread.
 */
object ServiceStatus {
    /** The word a service's lights say: disabled by its own switch, unknown (not read), up, on but not healthy, or down. Pure. */
    fun word(l: Lights): String = when {
        l.disabled -> "disabled"
        l.on == null -> "unknown"
        l.on && l.healthy == true -> "up"
        l.on -> "on, probe not healthy"
        else -> "down"
    }

    /** HomeModel's row name -> the card's declared key. */
    private val KEYS = mapOf(
        "Server" to BackgroundCards.Webserver.SERVER, "Pages" to BackgroundCards.Webserver.PAGES, "API" to BackgroundCards.Webserver.API,
        "SSHD" to BackgroundCards.Webserver.SSHD, "ADB Shell" to BackgroundCards.Webserver.ADB_SHELL,
    )

    /** Pure: the five lines from the Home Summary rows ("up · pid 4242 · up 3m", "down · not answering: reason"). */
    fun fields(rows: List<HomeModel.SumRow>): Map<String, String> = rows.mapNotNull { r ->
        KEYS[r.name]?.let { k -> k to (listOf(word(r.lights), r.msg).filter { it.isNotBlank() }.joinToString(" · ") +
            if (r.cause.isNotBlank()) " (${r.cause})" else "") }
    }.toMap()

    /** Blocking: read the live state the Home page reads and turn it into [fields]. Empty when the server does not answer at all. */
    fun read(ctx: Context): Map<String, String> = runCatching {
        fun obj(path: String): JSONObject? = (Api.getBlocking(path) as? Api.Reply.Ok)?.value as? JSONObject
        val pw = obj(Api.POWER)
        val serving = obj(Api.SERVING)
        val health = serving?.let { s -> kotlinx.coroutines.runBlocking { (Api.getDiag(Api.HEALTH, s) as? Api.Reply.Ok)?.value as? JSONObject } }
        val live = runCatching { com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide.readLive(ctx) }.getOrDefault(AdbLive(false, null, null))
        fields(HomeModel.summaryRows(pw, health, obj(Api.SERVED), obj(Api.SSHD), obj(Api.ADB_SHELL), live))
    }.getOrDefault(emptyMap())

    /** Replace the service lines of [card]'s fields by [services] (every other field kept, in place); a missing line is appended. */
    fun merge(fields: List<Pair<String, String>>, services: Map<String, String>): List<Pair<String, String>> {
        if (services.isEmpty()) return fields
        val seen = HashSet<String>()
        val out = fields.map { (k, v) -> if (k in services) { seen += k; k to services.getValue(k) } else k to v }.toMutableList()
        BackgroundCards.Webserver.SERVICES.filter { it in services && it !in seen }.forEach { out += it to services.getValue(it) }
        return out
    }
}
