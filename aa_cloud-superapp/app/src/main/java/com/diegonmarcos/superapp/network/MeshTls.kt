package com.diegonmarcos.superapp.network

import android.content.Context
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.network.mesh.ProbeV2x
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * #2014 The TLS handshake of the L6 row: a socket bound to the VPN network connects to the ADDRESS the hub resolver gave for a
 * declared mesh host, then shakes hands with that host's name as SNI under the platform's default trust (the app's network
 * security config: user-installed CAs are not trusted). The platform checks the chain; the name is checked here with the
 * platform's verifier, because a bare TLS socket does not check it. Nothing is sent after the handshake: no HTTP request.
 *
 * The trust anchor is then looked up in Android's CA store by its subject, to say whether it is a system or a user CA.
 */
object MeshTls {
    fun read(ctx: Context, host: String, ip: String, port: Int, timeoutMs: Int): ProbeV2x.TlsReading {
        val raw = Socket()
        try {
            TunnelBinder(ctx).bind(raw, C3MeshProbe.VIA_TUNNEL)
            raw.connect(InetSocketAddress(ip, port), timeoutMs)
            raw.soTimeout = timeoutMs
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
            return ssl.use { s ->
                s.startHandshake()
                val session = s.session
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) throw SSLPeerUnverifiedException("the certificate does not name $host")
                val chain = session.peerCertificates.filterIsInstance<X509Certificate>()
                val leaf = chain.firstOrNull() ?: throw SSLPeerUnverifiedException("the server sent no X.509 certificate")
                val sans = runCatching { leaf.subjectAlternativeNames?.filter { it.size >= 2 && it[0] == 2 }?.map { it[1].toString() } }.getOrNull().orEmpty()
                val (anchor, name) = anchorOf(chain.last())
                ProbeV2x.TlsReading(organisation(leaf.issuerX500Principal.name), sans, leaf.notAfter.time, anchor, name)
            }
        } finally { runCatching { raw.close() } }
    }

    /** "O=Let's Encrypt" out of an RFC 2253 name, else its CN, else the whole name. */
    fun organisation(dn: String): String {
        val parts = dn.split(Regex("(?<!\\\\),")).map { it.trim() }
        fun of(k: String) = parts.firstOrNull { it.startsWith("$k=", ignoreCase = true) }?.substringAfter('=')?.replace("\\,", ",")
        return of("O") ?: of("CN") ?: dn
    }

    /** (system | user | unknown, the anchor's name): the CA in Android's store that signed [last], or [last] itself when it is a root. */
    private fun anchorOf(last: X509Certificate): Pair<String, String> = runCatching {
        val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        var found: Pair<String, String>? = null
        for (alias in ks.aliases()) {
            val c = ks.getCertificate(alias) as? X509Certificate ?: continue
            val signs = c.subjectX500Principal == last.issuerX500Principal && runCatching { last.verify(c.publicKey) }.isSuccess
            if (!signs && c != last) continue
            val kind = if (alias.startsWith("user:")) "user" else "system"
            // a user CA that anchors the chain is the finding, whatever the system store also holds
            if (found == null || kind == "user") found = kind to organisation(c.subjectX500Principal.name)
        }
        found ?: ("unknown" to "")
    }.getOrDefault("unknown" to "")
}
