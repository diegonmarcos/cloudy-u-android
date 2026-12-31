// SPDX-License-Identifier: Apache-2.0
package com.diegonmarcos.superapp.netwg

import android.util.Log
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * #2516 The one local DNS: every lookup of every app, taken off the tunnel by libwg-go's dnsrouter,
 * is answered here. Mesh names go to the fleet resolvers and nowhere else; every other name walks the
 * chain, moving on after [Spec.timeoutMs], SERVFAIL or REFUSED. No server is named here: all of them
 * arrive in the SuperApp's spec (build.json::ui.dns).
 */
object LocalDnsRouter {
    private const val TAG = "LocalDns"

    /** One upstream. [tls] = the DoT certificate name, "" = plain DNS; [mesh] = reached through the tunnel. */
    data class Step(val ip: String, val tls: String = "", val mesh: Boolean = false) {
        val label get() = if (mesh) "mesh $ip" else if (tls.isNotEmpty()) "DoT $tls $ip" else "plain $ip"
    }

    data class Spec(val addresses: List<String>, val zones: List<String>, val chain: List<Step>, val timeoutMs: Int) {
        val mesh get() = chain.filter { it.mesh }
        fun isMesh(name: String) = name.trimEnd('.').lowercase().let { n -> zones.any { n == it || n.endsWith(".$it") } }
        fun stepsFor(name: String) = if (isMesh(name) && mesh.isNotEmpty()) mesh else chain
    }

    /** Null = off (blank, unreadable or without a chain). */
    fun parse(json: String?): Spec? = runCatching {
        val o = JSONObject(json!!)
        fun list(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
        val chain = o.getJSONArray("chain").let { a ->
            (0 until a.length()).map { a.getJSONObject(it).let { s -> Step(s.getString("ip"), s.optString("tls"), s.optBoolean("mesh")) } }
        }
        Spec(list("address"), list("zones").map { it.lowercase() }, chain, o.optInt("timeoutMs", 800))
            .takeIf { it.chain.isNotEmpty() && it.addresses.isNotEmpty() }
    }.getOrNull()

    /** The first question's name. */
    fun queryName(q: ByteArray): String {
        val out = StringBuilder()
        var i = 12
        while (i < q.size) {
            val n = q[i].toInt() and 0xff
            if (n == 0 || n > 63 || i + 1 + n > q.size) break
            if (out.isNotEmpty()) out.append('.')
            out.append(String(q, i + 1, n, Charsets.US_ASCII))
            i += n + 1
        }
        return out.toString()
    }

    private fun rcode(r: ByteArray) = r[3].toInt() and 0x0f

    /** Walk the chain: the answer and the step that gave it; SERVFAIL and "none" when all missed. */
    fun resolve(spec: Spec, q: ByteArray, exchange: (Step, ByteArray, Int) -> ByteArray?): Pair<ByteArray, String> {
        for (step in spec.stepsFor(queryName(q))) {
            val r = runCatching { exchange(step, q, spec.timeoutMs) }.getOrNull() ?: continue
            if (r.size >= 12 && r[0] == q[0] && r[1] == q[1] && rcode(r) != 2 && rcode(r) != 5) return r to step.label
        }
        val fail = q.copyOf()
        fail[2] = (fail[2].toInt() or 0x80).toByte()
        fail[3] = 0x82.toByte() // recursion available, SERVFAIL
        return fail to "none"
    }

    private fun exchange(step: Step, q: ByteArray, timeoutMs: Int, protect: Protect): ByteArray {
        val server = InetAddress.getByName(step.ip)
        if (step.tls.isEmpty()) DatagramSocket().use { s ->
            if (!step.mesh) protect.datagram(s)
            s.soTimeout = timeoutMs
            s.connect(server, DNS_PORT)
            s.send(DatagramPacket(q, q.size))
            val p = DatagramPacket(ByteArray(65535), 65535)
            s.receive(p)
            return p.data.copyOf(p.length)
        }
        return Socket().use { raw ->
            raw.bind(null) // gives it a descriptor to protect
            protect.stream(raw)
            raw.connect(InetSocketAddress(server, DOT_PORT), timeoutMs)
            raw.soTimeout = timeoutMs
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, step.tls, DOT_PORT, true) as SSLSocket
            tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            DataOutputStream(tls.outputStream).apply { writeShort(q.size); write(q); flush() }
            val input = DataInputStream(tls.inputStream)
            ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
        }
    }

    /** How an upstream socket escapes the tunnel. */
    class Protect(val datagram: (DatagramSocket) -> Unit, val stream: (Socket) -> Unit)

    private const val DNS_PORT = 53
    private const val DOT_PORT = 853

    @Volatile var spec: Spec? = null
    @Volatile var queries = 0L
        private set
    @Volatile var failed = 0L
        private set
    private var server: DatagramSocket? = null
    private val pool by lazy { Executors.newFixedThreadPool(8) }

    /** Start listening once; the loopback port the tun side sends to. */
    @Synchronized fun port(protect: Protect): Int {
        server?.let { return it.localPort }
        val s = DatagramSocket(0, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        server = s
        Thread({
            val buf = ByteArray(65535)
            while (!s.isClosed) runCatching {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val m = buf.copyOf(p.length)
                val from = p.socketAddress
                pool.execute { runCatching { answer(s, m, from, protect) }.onFailure { Log.w(TAG, "lookup dropped", it) } }
            }.onFailure { Log.w(TAG, "receive", it) }
        }, "local-dns").apply { isDaemon = true }.start()
        return s.localPort
    }

    private fun answer(s: DatagramSocket, m: ByteArray, from: java.net.SocketAddress, protect: Protect) {
        val head = 1 + 2 * ((if (m[0].toInt() == 6) 16 else 4) + 2)
        if (m.size < head + 12) return
        val q = m.copyOfRange(head, m.size)
        val current = spec ?: return
        val (r, route) = resolve(current, q) { step, query, t -> exchange(step, query, t, protect) }
        queries++
        if (route == "none") failed++
        Log.d(TAG, "lookup ${queryName(q)} -> $route rcode ${rcode(r)}")
        val out = m.copyOf(head) + r
        s.send(DatagramPacket(out, out.size, from))
    }

    fun status(): String = JSONObject().put("on", spec != null).put("address", spec?.addresses?.joinToString(", ").orEmpty())
        .put("queries", queries).put("failed", failed).toString()
}
