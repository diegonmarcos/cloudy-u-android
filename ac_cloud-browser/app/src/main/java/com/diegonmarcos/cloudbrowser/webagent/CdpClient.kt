package com.diegonmarcos.cloudbrowser.webagent

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom

/**
 * #2261 the small DevTools protocol client of the Browser Use / WebBrain engine: the target list over HTTP and one page's WebSocket
 * (RFC 6455, client frames masked), over whatever streams it is handed. In the app those are this process's own abstract socket
 * ([CdpTransport]); it opens nothing itself. No Origin header is sent, and Host is localhost (the DevTools server checks both).
 */
object CdpHttp {
    fun targets(i: InputStream, o: OutputStream): JSONArray {
        o.write("GET /json/list HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray()); o.flush()
        val head = head(i)
        val len = Regex("(?im)^content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toInt()
        val body = if (len != null) ByteArray(len).also { DataInputStream(i).readFully(it) } else i.readBytes()
        return JSONArray(String(body, Charsets.UTF_8))
    }

    fun upgrade(i: InputStream, o: OutputStream, path: String) {
        val key = java.util.Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
        o.write(("GET $path HTTP/1.1\r\nHost: localhost\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray()); o.flush()
        val head = head(i)
        if (!head.startsWith("HTTP/1.1 101")) throw Refused("DevTools refused the page: ${head.substringBefore("\r\n")}")
    }

    private fun head(i: InputStream): String {
        val b = ByteArrayOutputStream(); var last4 = 0
        while (last4 != 0x0d0a0d0a) { val c = i.read(); if (c < 0 || b.size() > 16384) throw Refused("DevTools closed the connection"); b.write(c); last4 = (last4 shl 8) or c }
        return b.toString("ISO-8859-1")
    }
}

/** JSON-RPC over the page's WebSocket; events are skipped, a `{"error"}` answer is thrown. */
class CdpSession(input: InputStream, private val output: OutputStream) {
    private val input = DataInputStream(input)
    private var seq = 0

    @Synchronized fun call(method: String, params: JSONObject = JSONObject()): JSONObject {
        val id = ++seq
        send(0x1, JSONObject().put("id", id).put("method", method).put("params", params).toString().toByteArray())
        while (true) {
            val m = JSONObject(receive())
            if (m.optInt("id", -1) != id) continue
            m.optJSONObject("error")?.let { throw Refused("$method: ${it.optString("message")}") }
            return m.optJSONObject("result") ?: JSONObject()
        }
    }

    private fun send(opcode: Int, payload: ByteArray) {
        val f = ByteArrayOutputStream()
        f.write(0x80 or opcode)
        when {
            payload.size < 126 -> f.write(0x80 or payload.size)
            payload.size < 65536 -> { f.write(0x80 or 126); f.write(payload.size shr 8); f.write(payload.size and 0xff) }
            else -> { f.write(0x80 or 127); for (s in 56 downTo 0 step 8) f.write((payload.size.toLong() shr s).toInt() and 0xff) }
        }
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        f.write(mask)
        payload.forEachIndexed { k, b -> f.write(b.toInt() xor mask[k % 4].toInt()) }
        output.write(f.toByteArray()); output.flush()
    }

    private fun receive(): String {
        val message = ByteArrayOutputStream()
        while (true) {
            val first = input.readUnsignedByte()
            val second = input.readUnsignedByte()
            var len = (second and 0x7f).toLong()
            if (len == 126L) len = input.readUnsignedShort().toLong() else if (len == 127L) len = input.readLong()
            if (len < 0 || len + message.size() > MAX) throw Refused("DevTools answer too large")
            val mask = if (second and 0x80 != 0) ByteArray(4).also { input.readFully(it) } else null
            val data = ByteArray(len.toInt()).also { input.readFully(it) }
            mask?.let { m -> for (k in data.indices) data[k] = (data[k].toInt() xor m[k % 4].toInt()).toByte() }
            when (first and 0x0f) {
                0x8 -> throw Refused("DevTools closed the page")
                0x9 -> send(0xA, data)
                0xA -> {}
                else -> { message.write(data); if (first and 0x80 != 0) return message.toString("UTF-8") }
            }
        }
    }

    private companion object { const val MAX = 16 * 1024 * 1024 }
}
