package com.diegonmarcos.superapp.wifi

import android.content.Context
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.coroutineContext

/** Where the scanner streams its rows: each call is one answer, stamped by the scanner, so the page fills in as hosts and ports reply. */
interface LanSink {
    fun host(h: LanHost)
    fun port(p: PortRow)
    fun web(w: WebRow)
    fun disc(d: DiscRow)
    fun mapping(ip: String, m: PortMapping)
    fun note(s: String)
    fun progress(done: Int, total: Int)
    fun phase(p: String)
    fun reach(count: Int, gatewayUp: Boolean)
}

/**
 * The LAN scanner of the Link tab (#2000), scoped to the network the device is joined to. [passive] (ARP table, mDNS listen through
 * NsdManager, SSDP NOTIFY listen) runs freely. [active] (host sweep, port scan with banners, HTTP title / headers / fixed common
 * paths, NetBIOS + SMB2 negotiate, UPnP description + IGD mapping query, WS-Discovery probe) calls [ScanGate.requireActive] first and
 * every probe re-checks the gate and that the target is inside the joined subnet ([LanScope]). Fingerprinting and enumeration only:
 * no login, no write, no brute force, no broker subscription; paths are the five of [PathProbe]. Heavy work runs on Dispatchers.IO
 * under strict timeouts and a semaphore; every coroutine honours cancellation (Stop).
 */
class LanScanner(
    private val ctx: Context,
    private val cfg: WifiConfig,
    private val gate: ScanGate,
    private val vendorOf: (String) -> String,
    private val netOf: () -> Network?,
    private val listen: Boolean = true,
) {
    private class Acc {
        var mac = ""; var hostname = ""; var ssdp = ""; var upnpType = ""; var rtt: Double? = null
        val ports = HashSet<Int>(); val mdns = HashSet<String>(); val sources = LinkedHashSet<String>()
    }

    private val hosts = ConcurrentHashMap<String, Acc>()
    private val ssdpLoc = ConcurrentHashMap<String, String>()
    private val heard = ConcurrentHashMap.newKeySet<String>()
    private val reachable = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var link = LinkSnapshot()
    @Volatile private var scope = LanScope("", 0)

    private fun now() = System.currentTimeMillis()
    private fun key(l: LinkSnapshot) = ScanGate.networkKey(l.bssid, l.ipv4, l.prefix)
    private val tmo: Int get() = cfg.portTimeoutMs.coerceIn(300, 1500)

    private fun bind(l: LinkSnapshot) { link = l; scope = LanScope(l.ipv4, l.prefix.takeIf { it > 0 } ?: 24) }

    /** Every active probe goes through here: gate acknowledged for this network AND target inside the joined subnet. */
    private fun guard(ip: String) { gate.requireActive(key(link)); scope.require(ip) }

    private fun emit(sink: LanSink, ip: String, src: String, f: (Acc) -> Unit = {}) {
        val a = hosts.getOrPut(ip) { Acc() }
        val h = synchronized(a) {
            f(a); a.sources += src
            val gw = ip == link.gateway
            val mac = a.mac.ifEmpty { if (gw) link.bssid else "" }
            val vendor = if (mac.isNotEmpty()) vendorOf(mac) else ""
            val (kind, why) = PeerType.infer(PeerEvidence(vendor, a.hostname, a.ports.toSet(), a.mdns.toSet(), a.ssdp, gw, OuiTable.isLocallyAdministered(mac), a.upnpType))
            LanHost(ip, mac, vendor, a.hostname, kind, why, a.sources.toSet(), a.rtt, now())
        }
        sink.host(h)
    }

    // ---------------- PASSIVE ----------------

    /** ARP table, mDNS and SSDP listening. No packet is sent to a host's ports; needs no acknowledgment. */
    suspend fun passive(l: LinkSnapshot, sink: LanSink) = withContext(Dispatchers.IO) {
        bind(l)
        sink.phase("passive")
        if (l.ipv4.isNotEmpty()) emit(sink, l.ipv4, "self") { it.hostname = it.hostname.ifEmpty { "this phone" } }
        if (l.gateway.isNotEmpty()) emit(sink, l.gateway, "gateway")
        readArp(sink)
        if (listen) coroutineScope {
            val a = async { runCatching { mdns(sink) } }
            val b = async { runCatching { ssdpListen(sink) } }
            a.await(); b.await()
        }
        if (listen) readArp(sink)
        Unit
    }

    /** /proc/net/arp, else `ip neigh`: Android 10+ usually denies both to an app, which the note says (no silent empty table). */
    private fun readArp(sink: LanSink) {
        var entries = runCatching { ArpParser.parseProc(File("/proc/net/arp").readText()) }.getOrNull()
        var src = "arp"
        if (entries.isNullOrEmpty()) {
            entries = runCatching {
                val p = ProcessBuilder("ip", "neigh", "show").redirectErrorStream(true).start()
                val t = p.inputStream.bufferedReader().readText(); p.waitFor(); ArpParser.parseNeigh(t)
            }.getOrNull(); src = "neigh"
        }
        if (entries.isNullOrEmpty()) { sink.note("ARP table not readable on this Android (API 29+ blocks it for apps): MACs come from NetBIOS / BSSID only"); return }
        for (e in entries) {
            if (!scope.contains(e.ip) || e.ip == link.ipv4) continue
            heard += e.ip
            emit(sink, e.ip, src) { it.mac = e.mac }
        }
    }

    private suspend fun mdns(sink: LanSink) {
        val types = (listOf("_http._tcp", "_https._tcp", "_airplay._tcp", "_googlecast._tcp", "_ipp._tcp", "_printer._tcp", "_smb._tcp", "_raop._tcp", "_workstation._tcp", "_ssh._tcp", "_hap._tcp", "_device-info._tcp", "_rtsp._tcp") + cfg.nsdTypes)
            .map { it.trim('.').removeSuffix(".local") }.filter { it.startsWith("_") }.distinct()
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val found = ConcurrentHashMap<String, NsdServiceInfo>()
        val ls = ArrayList<NsdManager.DiscoveryListener>()
        withMulticast {
            withContext(Dispatchers.Main) {
                for (t in types) {
                    val l = object : NsdManager.DiscoveryListener {
                        override fun onDiscoveryStarted(s: String) {}
                        override fun onDiscoveryStopped(s: String) {}
                        override fun onStartDiscoveryFailed(s: String, e: Int) {}
                        override fun onStopDiscoveryFailed(s: String, e: Int) {}
                        override fun onServiceFound(s: NsdServiceInfo) { found.putIfAbsent(s.serviceName + "|" + s.serviceType, s) }
                        override fun onServiceLost(s: NsdServiceInfo) {}
                    }
                    runCatching { nsd.discoverServices(t, NsdManager.PROTOCOL_DNS_SD, l); ls += l }
                }
                delay(cfg.nsdMs.coerceAtLeast(4000))
                ls.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
                for (s in found.values) {
                    val r = resolve(nsd, s) ?: continue
                    @Suppress("DEPRECATION")
                    val ip = (if (Build.VERSION.SDK_INT >= 34) r.hostAddresses.firstOrNull() else r.host)?.hostAddress ?: continue
                    if (!scope.contains(ip)) continue
                    val type = r.serviceType.trim('.').removeSuffix(".local")
                    val txt = runCatching { r.attributes.entries.take(4).joinToString(" ") { (k, v) -> k + "=" + String(v ?: ByteArray(0), Charsets.UTF_8).take(30) } }.getOrDefault("")
                    heard += ip
                    emit(sink, ip, "mdns") { a -> a.mdns += type; if (a.hostname.isEmpty()) a.hostname = r.serviceName.take(40) }
                    sink.disc(DiscRow("mDNS", ip, r.serviceName.take(48), "$type:${r.port}", txt, now()))
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, s: NsdServiceInfo): NsdServiceInfo? {
        var out: NsdServiceInfo? = null; var finished = false
        runCatching {
            nsd.resolveService(s, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, e: Int) { finished = true }
                override fun onServiceResolved(i: NsdServiceInfo) { out = i; finished = true }
            })
        }.onFailure { return null }
        var waited = 0
        while (!finished && waited < 2500) { delay(50); waited += 50 }
        return out
    }

    /** Listens for SSDP NOTIFY announcements (UPnP devices announce themselves): no M-SEARCH is sent here. */
    private suspend fun ssdpListen(sink: LanSink) = withMulticast {
        MulticastSocket(null).use { s ->
            s.reuseAddress = true; s.bind(InetSocketAddress(Ssdp.PORT)); s.soTimeout = 500
            netOf()?.let { runCatching { it.bindSocket(s) } }
            s.joinGroup(InetAddress.getByName(Ssdp.ADDR))
            val end = now() + cfg.ssdpMs.coerceAtLeast(6000)
            val buf = ByteArray(4096)
            while (now() < end) {
                coroutineContext.ensureActive()
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                onSsdp(sink, p.address.hostAddress.orEmpty(), String(buf, 0, p.length, Charsets.UTF_8))
            }
        }
    }

    private fun onSsdp(sink: LanSink, ip: String, text: String) {
        val h = Ssdp.headers(text); if (h.isEmpty() || !scope.contains(ip) || ip == link.ipv4) return
        val nt = h["NT"] ?: h["ST"] ?: ""
        h["LOCATION"]?.let { ssdpLoc.putIfAbsent(ip, it) }
        heard += ip
        emit(sink, ip, "ssdp") { it.ssdp = it.ssdp.ifEmpty { (h["SERVER"] ?: "") + " " + nt }.trim() }
        sink.disc(DiscRow("SSDP", ip, (h["SERVER"] ?: "").take(60), nt.take(70), h["LOCATION"].orEmpty().take(70), now()))
    }

    // ---------------- ACTIVE (gated) ----------------

    /** Sweep + port scan + HTTP / NetBIOS / SMB / UPnP / WS-Discovery on the joined subnet. Throws [ScanNotAuthorized] without the acknowledgment. */
    suspend fun active(l: LinkSnapshot, sink: LanSink) = withContext(Dispatchers.IO) {
        bind(l)
        gate.requireActive(key(l))
        sink.phase("sweep")
        val targets = Ipv4.sweepHosts(l.ipv4, l.prefix.takeIf { it > 0 } ?: 24)
        sink.progress(0, targets.size)
        val sock = Semaphore(cfg.portConcurrency.coerceIn(8, 96))
        var done = 0
        coroutineScope {
            // 1) multicast discovery queries run alongside the sweep
            val side = async { runCatching { ssdpSearch(sink) }; runCatching { wsDiscovery(sink) } }
            // 2) the sweep: each live host is fingerprinted as soon as it answers (rows stream in)
            targets.map { ip ->
                async {
                    val up = sock.withPermit { coroutineContext.ensureActive(); probeAlive(ip, sink) }
                    synchronized(this@LanScanner) { done++; sink.progress(done, targets.size) }
                    if (up) fingerprint(ip, sock, sink)
                }
            }.awaitAll()
            side.await()
        }
        sink.phase("upnp")
        for ((ip, loc) in ssdpLoc.entries.toList()) { coroutineContext.ensureActive(); runCatching { upnp(ip, loc, sink) } }
        sink.reach(reachable.size, l.gateway in reachable)
        sink.phase("")
    }

    private fun socket(): Socket = Socket().also { s -> netOf()?.let { runCatching { it.bindSocket(s) } } }

    /** Up when ICMP echo answers or any TCP answer (open or refused) comes back. */
    private suspend fun probeAlive(ip: String, sink: LanSink): Boolean {
        guard(ip)
        val t0 = System.nanoTime()
        var up = runCatching { InetAddress.getByName(ip).isReachable(cfg.sweepTimeoutMs) }.getOrDefault(false)
        var rtt = if (up) (System.nanoTime() - t0) / 1e6 else null
        if (!up) for (p in listOf(445, 80, 443, 22, 8080, 62078, 5353)) {
            coroutineContext.ensureActive()
            val t1 = System.nanoTime()
            val r = try { socket().use { it.connect(InetSocketAddress(ip, p), tmo) }; true } catch (e: java.net.ConnectException) { true } catch (e: Exception) { false }
            if (r) { up = true; rtt = (System.nanoTime() - t1) / 1e6; break }
        }
        if (up) { reachable += ip; emit(sink, ip, "sweep") { it.rtt = rtt }; sink.reach(reachable.size, link.gateway in reachable) }
        return up
    }

    private suspend fun fingerprint(ip: String, sock: Semaphore, sink: LanSink) {
        guard(ip)
        runCatching { reverseAndNetbios(ip, sink) }
        val open = coroutineScope {
            PortCatalog.PORTS.map { port -> async { sock.withPermit { coroutineContext.ensureActive(); scanPort(ip, port, sink) } } }.awaitAll()
        }.filterNotNull().toSet()
        if (445 in open) runCatching { smb(ip, sink) }
        for (p in PortCatalog.PORTS.filter { it in open && PortCatalog.isWeb(it) }) { coroutineContext.ensureActive(); runCatching { web(ip, p, sink) } }
    }

    private fun reverseAndNetbios(ip: String, sink: LanSink) {
        guard(ip)
        val rev = runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip }
        val nb = runCatching {
            DatagramSocket().use { s ->
                s.soTimeout = cfg.netbiosMs.coerceIn(300, 1500)
                val q = NetBios.nodeStatusRequest()
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(ip), 137))
                val buf = ByteArray(1024); val p = DatagramPacket(buf, buf.size); s.receive(p)
                NetBiosTable.parse(buf.copyOf(p.length))
            }
        }.getOrNull()
        if (rev != null || nb != null) emit(sink, ip, if (nb != null) "netbios" else "dns") { a ->
            if (a.hostname.isEmpty()) a.hostname = (nb?.host?.takeIf { it.isNotEmpty() } ?: rev).orEmpty()
            if (a.mac.isEmpty() && nb != null) a.mac = nb.mac
        }
        if (nb != null) sink.disc(DiscRow("NetBIOS", ip, nb.host, "workgroup " + nb.workgroup.ifEmpty { "-" }, (if (nb.fileServer) "file server · " else "") + nb.names.take(5).joinToString(" "), now()))
    }

    /** One TCP connect; an open web port is only noted here (title / headers come from [web]); other open ports are read for a greeting banner. */
    private suspend fun scanPort(ip: String, port: Int, sink: LanSink): Int? {
        guard(ip)
        val s = socket()
        try {
            s.connect(InetSocketAddress(ip, port), tmo)
            var banner = ""
            if (!PortCatalog.isWeb(port)) {
                // Greeting banners only (SSH, MySQL, FTP, SMTP, VNC send one unprompted); nothing is written to the service.
                s.soTimeout = 600
                banner = runCatching { val b = ByteArray(160); val n = s.getInputStream().read(b); if (n > 0) String(b, 0, n, Charsets.ISO_8859_1) else "" }.getOrDefault("")
            }
            emit(sink, ip, "ports") { it.ports += port }
            sink.port(PortRow(ip, port, PortCatalog.fingerprint(port, banner), banner.trim().lineSequence().firstOrNull().orEmpty().filter { it.code in 32..126 }.take(60), "", now()))
            return port
        } catch (e: Exception) { return null } finally { runCatching { s.close() } }
    }

    private val trustAll: SSLContext by lazy {
        // A LAN device's own certificate is read to fingerprint it (self-signed is the norm); nothing is sent that depends on trusting it.
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }), null) }
    }

    /** One GET, response capped at [cap] bytes; null when nothing answers. */
    private fun httpGet(ip: String, port: Int, tls: Boolean, path: String, cap: Int): String? {
        guard(ip)
        val raw = socket()
        return try {
            raw.connect(InetSocketAddress(ip, port), tmo); raw.soTimeout = 1500
            val s: Socket = if (tls) (trustAll.socketFactory.createSocket(raw, ip, port, true) as SSLSocket).also { it.startHandshake() } else raw
            s.getOutputStream().apply { write("GET $path HTTP/1.0\r\nHost: $ip\r\nUser-Agent: CloudWifi-LanScan/1.0\r\nAccept: */*\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            val buf = java.io.ByteArrayOutputStream(); val b = ByteArray(2048)
            try { while (buf.size() < cap) { val n = s.getInputStream().read(b); if (n < 0) break; buf.write(b, 0, n) } } catch (e: SocketTimeoutException) { /* what arrived is enough */ }
            String(buf.toByteArray(), Charsets.ISO_8859_1)
        } catch (e: Exception) { null } finally { runCatching { raw.close() } }
    }

    private fun web(ip: String, port: Int, sink: LanSink) {
        val tls = PortCatalog.isTls(port)
        var info = HttpFingerprint.parse(httpGet(ip, port, tls, "/", 12000) ?: "")
        if (info == null && !tls) { info = HttpFingerprint.parse(httpGet(ip, port, true, "/", 12000) ?: "") }   // a TLS service on a plain-looking port
        val scheme = if (tls || (info != null && PortCatalog.isTls(port))) "https" else "http"
        if (info == null) return
        val http = "${info.status} ${info.title.take(36)}".trim()
        sink.port(PortRow(ip, port, PortCatalog.service(port) + " " + scheme, info.server, http, now()))
        val robots = HttpFingerprint.parse(httpGet(ip, port, tls, "/robots.txt", 2500) ?: "")?.status?.let { PathProbe.label(it) } ?: "-"
        val sitemap = HttpFingerprint.parse(httpGet(ip, port, tls, "/sitemap.xml", 2500) ?: "")?.status?.let { PathProbe.label(it) } ?: "-"
        val paths = LinkedHashMap<String, String>()
        for (p in PathProbe.PATHS) paths[p] = HttpFingerprint.parse(httpGet(ip, port, tls, p, 1500) ?: "")?.status?.let { PathProbe.label(it) } ?: "-"
        sink.web(WebRow(ip, port, scheme, info.status, info.title, info.server, info.poweredBy, robots, sitemap, paths, now()))
    }

    /** SMB2 NEGOTIATE only: dialect and signing. Shares and OS need a login, which this scanner never does, so they are not listed. */
    private fun smb(ip: String, sink: LanSink) {
        guard(ip)
        val s = socket()
        try {
            s.connect(InetSocketAddress(ip, 445), tmo); s.soTimeout = 1500
            s.getOutputStream().apply { write(SmbProbe.negotiateRequest()); flush() }
            val b = ByteArray(512); val n = s.getInputStream().read(b)
            val d = if (n > 0) SmbProbe.parse(b.copyOf(n)) else null
            if (d != null) sink.disc(DiscRow("SMB", ip, d, "tcp/445", "shares / OS need a login: not enumerated", now()))
        } catch (e: Exception) { /* no answer */ } finally { runCatching { s.close() } }
    }

    private suspend fun ssdpSearch(sink: LanSink) = withMulticast {
        DatagramSocket().use { s ->
            s.soTimeout = 400
            netOf()?.let { runCatching { it.bindSocket(s) } }
            val m = Ssdp.mSearch().toByteArray(); val g = InetAddress.getByName(Ssdp.ADDR)
            repeat(2) { s.send(DatagramPacket(m, m.size, g, Ssdp.PORT)) }
            val end = now() + cfg.ssdpMs.coerceAtLeast(3000); val buf = ByteArray(4096)
            while (now() < end) {
                coroutineContext.ensureActive()
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                onSsdp(sink, p.address.hostAddress.orEmpty(), String(buf, 0, p.length, Charsets.UTF_8))
            }
        }
    }

    private suspend fun wsDiscovery(sink: LanSink) = withMulticast {
        DatagramSocket().use { s ->
            s.soTimeout = 400
            netOf()?.let { runCatching { it.bindSocket(s) } }
            val m = WsDiscovery.probe().toByteArray()
            repeat(2) { s.send(DatagramPacket(m, m.size, InetAddress.getByName(WsDiscovery.ADDR), WsDiscovery.PORT)) }
            val end = now() + 3000; val buf = ByteArray(8192)
            while (now() < end) {
                coroutineContext.ensureActive()
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                val ip = p.address.hostAddress.orEmpty(); if (!scope.contains(ip)) continue
                val r = WsDiscovery.parse(String(buf, 0, p.length, Charsets.UTF_8)) ?: continue
                heard += ip; emit(sink, ip, "wsd")
                sink.disc(DiscRow("WS-Discovery", ip, r.first, r.second, "", now()))
            }
        }
    }

    private fun http(url: String, method: String = "GET", body: String? = null, headers: Map<String, String> = emptyMap()): String? {
        val host = runCatching { URL(url).host }.getOrNull() ?: return null
        guard(host)
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 1500; c.readTimeout = 2000; c.instanceFollowRedirects = false; c.requestMethod = method
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
            if (c.responseCode !in 200..299) null else c.inputStream.use { it.readBytes().take(65536).toByteArray().toString(Charsets.UTF_8) }
        } catch (e: Exception) { null } finally { c.disconnect() }
    }

    /** UPnP: the description XML a SSDP LOCATION points at (model, serial, firmware) and, on a gateway, the read-only IGD port-mapping list. */
    private fun upnp(ip: String, loc: String, sink: LanSink) {
        val xml = http(loc) ?: return
        val d = Upnp.parseDescription(xml)
        emit(sink, ip, "upnp") { a -> a.upnpType = d.deviceType; if (a.hostname.isEmpty()) a.hostname = d.friendly.take(40) }
        sink.disc(DiscRow("UPnP", ip, d.friendly.ifEmpty { d.model }, "${d.manufacturer} ${d.model} ${d.modelNumber}".trim(), "serial ${d.serial.ifEmpty { "-" }} · fw ${d.firmware.ifEmpty { "-" }} · ${d.deviceType} · ${d.services.take(4).joinToString(",")}", now()))
        val base = runCatching { URL(loc).let { it.protocol + "://" + it.host + (if (it.port > 0) ":" + it.port else "") } }.getOrNull() ?: return
        val (ctl, st) = Upnp.igdControl(xml, base) ?: return
        for (i in 0 until 32) {
            val r = http(ctl, "POST", Upnp.mappingRequest(st, i), mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPAction" to "\"$st#GetGenericPortMappingEntry\"")) ?: break
            val m = Upnp.parseMapping(r) ?: break
            sink.mapping(ip, m)
        }
    }

    private suspend fun <T> withMulticast(block: suspend () -> T): T {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching { wm?.createMulticastLock("cloud-wifi-lan")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        try { return block() } finally { runCatching { lock?.release() } }
    }

    /** Isolation verdict from what the passive listeners heard against what answered the active probes. */
    fun isolation(probed: Boolean): String {
        val gw = link.gateway
        val peers = heard.filter { it != gw && it != link.ipv4 }
        return Isolation.assess(gw in reachable, peers.size, peers.count { it in reachable }, probed)
    }

    fun reset() { hosts.clear(); ssdpLoc.clear(); heard.clear(); reachable.clear() }
}
