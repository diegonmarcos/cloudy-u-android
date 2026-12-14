package com.diegonmarcos.superapp.chat

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #2092 / #2103 PUSH WAKE OVER THE FLEET'S OWN NTFY (UnifiedPush style; no Firebase, no Google push dependency). The c3bot-relay publishes
 * one CONTENT-FREE message (the feed head, a number) to this device's own ntfy topic for every new item the owner did not write. A client
 * (Cloud SI's TopicsWakeService) holds one subscription on that topic with [Client] and, on a wake, runs its ordinary feed fetch
 * ([C3BotFeedClient] through its receive). Pure protocol and loop over a [Stream] seam, so the JVM tests drive it with a fake.
 *
 * The topic is an unguessable 64-hex value minted in CI and kept in the vault; it reaches the phone only through the sealed delivery bundle
 * (Cloud Account App credential [TOPIC_ID], granted to Cloud SI), never typed, never logged, never shown. The ntfy addresses come from
 * the fleet catalogue's `ntfy` service (Cloud SI build.json::topics.wake.service, baked as WAKE_MESH_URL / WAKE_PUBLIC_URL): the mesh name first (the
 * hub's mesh-only vhost, no credential), then the c3-pvt public route with the fleet bearer (the edge validates it and withholds it from
 * ntfy). On a reconnect `since=` the last message id asks ntfy for the wakes missed while the stream was down.
 */
object NtfyWake {
    /** Cloud Account's App credential id of this device's wake topic (vault delivery `delivery.appcred.ntfy.wake_topic`). */
    const val TOPIC_ID = "ntfy.wake_topic"
    /** The shape the relay accepts (wake.js TOPIC_RE): anything else is never subscribed to. */
    val TOPIC = Regex("^[A-Za-z0-9_-]{32,64}$")
    /** ntfy's keepalive is 45 s: a stream silent for longer than this is dead and reconnects. */
    const val READ_TIMEOUT_MS = 100_000
    const val BACKOFF_MAX_MS = 60_000L

    /** One leg: the stream URL and whether it carries the fleet bearer (the public route only; the mesh vhost takes no credential). */
    data class Leg(val url: String, val bearer: Boolean)

    /** The legs for [topic], mesh first; a blank base is no leg; [since] is the last message id seen ("" = only new ones). */
    fun legs(meshBase: String, publicBase: String, topic: String, since: String = ""): List<Leg> {
        if (!TOPIC.matches(topic)) return emptyList()
        val q = if (since.isNotBlank()) "?since=" + URLEncoder.encode(since, "UTF-8") else ""
        return listOfNotNull(
            meshBase.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { Leg("$it/$topic/json$q", false) },
            publicBase.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { Leg("$it/$topic/json$q", true) },
        )
    }

    /** One line of ntfy's JSON stream. Only `message` events wake; `open` and `keepalive` prove the stream is alive. */
    sealed interface Event {
        data class Wake(val id: String, val head: Long) : Event
        object Open : Event
        object Keepalive : Event
    }

    /** null for a line that is not ntfy's (never an exception: a bad line is skipped). The body is the head only; anything else is ignored. */
    fun parse(line: String): Event? = runCatching {
        if (line.isBlank()) return null
        val o = JSONObject(line)
        when (o.optString("event")) {
            "message" -> Event.Wake(o.optString("id"), o.optString("message").trim().toLongOrNull() ?: 0L)
            "open" -> Event.Open
            "keepalive" -> Event.Keepalive
            else -> null
        }
    }.getOrNull()

    /** Reads one stream until it ends; BLOCKS. [onLine] gets every line. An [IOException] when the leg did not answer or refused. */
    fun interface Stream {
        fun open(url: String, headers: Map<String, String>, onLine: (String) -> Unit)
    }

    /** The plain leg over HttpURLConnection: redirects never followed (a redirect is the edge's sign-in page), a non-200 is a refusal. */
    object HttpStream : Stream {
        override fun open(url: String, headers: Map<String, String>, onLine: (String) -> Unit) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 10_000; c.readTimeout = READ_TIMEOUT_MS
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                val code = c.responseCode
                if (code != 200) throw IOException("wake stream HTTP $code")
                c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(onLine) }
            } finally { c.disconnect() }
        }
    }

    /**
     * The subscription loop; BLOCKS until [stop] is set. Each round tries the legs in order (mesh first) and reads the first that opens until
     * it ends; a wake calls [onWake] with the head (the caller runs the feed fetch) and remembers its id ([saveSince]) so the next round
     * catches the wakes it missed. Nothing answered: [onState] false and a backoff of 1 s doubling to [BACKOFF_MAX_MS]. No topic or no leg:
     * returns at once (nothing to hold). [bearer] is read per round and sent on the public leg only.
     */
    class Client(
        private val meshBase: String, private val publicBase: String,
        private val topic: () -> String, private val bearer: () -> String,
        private val since: () -> String, private val saveSince: (String) -> Unit,
        private val onWake: (Long) -> Unit, private val onState: (Boolean) -> Unit = {},
        private val stream: Stream = HttpStream, private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    ) {
        val stop = AtomicBoolean(false)

        /** One round: true when a leg opened (and has now ended). */
        fun round(): Boolean {
            for (leg in legs(meshBase, publicBase, topic(), since())) {
                if (stop.get()) return false
                val h = LinkedHashMap<String, String>().apply { put("Accept", "application/x-ndjson") }
                if (leg.bearer) { val b = bearer(); if (b.isBlank()) continue; h["Authorization"] = "Bearer $b" }
                try {
                    var opened = false
                    stream.open(leg.url, h) { line ->
                        when (val e = parse(line)) {
                            is Event.Wake -> { opened = true; if (e.id.isNotEmpty()) saveSince(e.id); onWake(e.head) }
                            Event.Open, Event.Keepalive -> { if (!opened) { opened = true; onState(true) } }
                            null -> {}
                        }
                        if (stop.get()) throw IOException("stopped")
                    }
                    return true
                } catch (e: IOException) {
                    if (stop.get()) return false
                }
            }
            return false
        }

        fun run() {
            var attempt = 0
            while (!stop.get()) {
                if (!TOPIC.matches(topic()) || legs(meshBase, publicBase, topic()).isEmpty()) return
                if (round()) { attempt = 0; runCatching { sleep(1_000L) }; continue }   // the server ended the stream: reconnect, never in a tight loop
                onState(false)
                runCatching { sleep(minOf(BACKOFF_MAX_MS, 1_000L shl attempt.coerceIn(0, 6))) }
                attempt++
            }
        }
    }
}
