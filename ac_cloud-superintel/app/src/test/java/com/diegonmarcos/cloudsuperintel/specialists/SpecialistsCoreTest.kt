package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** #2217 A3 the binder's v2 rules: rows and states, the route envelope, the install state machine. */
class SpecialistsCoreTest {
    private val bundle = LocalExperts.Bundle.parse(File("../test/fixtures/c3ml/device-bundle.json").readText())
    private val experts = LocalExperts(bundle)
    private val payload = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
    private val gatewayExperts = JSONObject("""{"experts":[
        {"id":"lang-detect","label":"Language detection","tier":"tiny","task":"nlp/lang-detect","runtime":"builtin","device":true,"declared_bytes":0,"licence":"MIT"},
        {"id":"pii-redact","label":"PII redaction","tier":"tiny","task":"nlp/pii-redact","runtime":"builtin","device":true,"declared_bytes":0,"licence":"own"},
        {"id":"prompt-guard","label":"Prompt guard","tier":"tiny","task":"nlp/prompt-guard","runtime":"builtin","device":true,"declared_bytes":0,"licence":"own"},
        {"id":"linear-classify","label":"Linear classifiers","tier":"tiny","task":"tabular/linear-classify","runtime":"trained","device":true,"declared_bytes":0,"licence":"own"},
        {"id":"meta-gate","label":"Meta gate","tier":"tiny","task":"tabular/meta-gate","runtime":"builtin","device":true,"declared_bytes":0,"licence":"own"},
        {"id":"e5-small","label":"E5 small","tier":"lite","task":"nlp/embed","runtime":"onnx","device":true,"licence":"MIT","files":[{"name":"model.onnx","sha256":"$sha","bytes":${payload.size}}]},
        {"id":"bge-m3","label":"BGE-M3","tier":"lite","task":"nlp/embed","runtime":"proxy","device":false,"licence":"MIT"}]}""")

    private fun tmp(): File = Files.createTempDirectory("sp").toFile()

    @Test fun rowsAreTheDeviceExpertsWithThisPhonesState() {
        val root = tmp()
        val none = SpecialistsCore.rows(gatewayExperts, bundle = false, root = root).associateBy { it.id }
        assertEquals(listOf("lang-detect", "pii-redact", "prompt-guard", "linear-classify", "meta-gate", "e5-small"), SpecialistsCore.rows(gatewayExperts, false, root).map { it.id })
        assertEquals("ready", none.getValue("lang-detect").state)
        assertEquals("not_installed", none.getValue("pii-redact").state)
        assertEquals("not_installed", none.getValue("e5-small").state)
        assertEquals(payload.size.toLong(), none.getValue("e5-small").bytes)
        val withBundle = SpecialistsCore.rows(gatewayExperts, bundle = true, root = root).associateBy { it.id }
        assertEquals("ready", withBundle.getValue("pii-redact").state)
        assertEquals("ready", withBundle.getValue("meta-gate").state)
        File(root, "e5-small").mkdirs(); File(root, "e5-small/model.onnx").writeBytes(payload)
        assertEquals("installed", SpecialistsCore.rows(gatewayExperts, true, root).single { it.id == "e5-small" }.state)
        // No gateway answer yet: lang-detect is still listed and ready.
        assertEquals(listOf("lang-detect" to "ready"), SpecialistsCore.rows(null, false, root).map { it.id to it.state })
    }

    @Test fun routeAnswersTheGatewaysEnvelope() {
        val a = JSONObject(SpecialistsCore.route("""{"task":"nlp/pii-redact","payload":{"text":"Write to ana@example.org"}}""", experts, "r1", now = { 1000L }))
        assertEquals("nlp/pii-redact", a.getString("task"))
        assertEquals("Write to [EMAIL_1]", a.getJSONObject("result").getString("text"))
        assertEquals("device:si", a.getString("route_taken"))
        assertEquals(0.0, a.getDouble("cost_usd"), 0.0)
        assertEquals("r1", a.getString("request_id"))
        assertTrue(a.has("latency_ms"))
        fun err(s: String) = JSONObject(s).getJSONObject("error").getString("type")
        assertEquals("bad_request", err(SpecialistsCore.route("not json", experts, "r")))
        assertEquals("bad_request", err(SpecialistsCore.route("""{"payload":{}}""", experts, "r")))
        assertEquals("unknown_task", err(SpecialistsCore.route("""{"task":"vision/ocr","payload":{}}""", experts, "r")))
        assertEquals("blocked_pii", err(SpecialistsCore.route("""{"task":"nlp/pii-redact","payload":{"text":"ana@example.com","policy":"block"}}""", experts, "r")))
        // Before the bundle is installed: lang-detect answers, the bundle specialists are not installed (with the id to offer).
        assertEquals("eng", JSONObject(SpecialistsCore.route("""{"task":"nlp/lang-detect","payload":{"text":"Your parcel will be delivered tomorrow."}}""", null, "r")).getJSONObject("result").getString("lang"))
        val ni = JSONObject(SpecialistsCore.route("""{"task":"nlp/prompt-guard","payload":{"text":"x"}}""", null, "r")).getJSONObject("error")
        assertEquals("expert_not_installed", ni.getString("type")); assertEquals("prompt-guard", ni.getString("expert"))
    }

    @Test fun routeFdReadsTheTextFromTheDescriptor() {
        val big = "Write to ana@example.org. ".repeat(60_000)   // 1.5 MB: over the binder transaction limit
        val a = JSONObject(SpecialistsCore.routeFd("""{"task":"nlp/pii-redact","payload":{"policy":"mask"}}""", ByteArrayInputStream(big.toByteArray()), experts, "r"))
        assertEquals(60_000, a.getJSONObject("result").getInt("count"))
        assertEquals("bad_request", JSONObject(SpecialistsCore.routeFd("""{"task":"nlp/pii-redact"}""", ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28)), experts, "r")).getJSONObject("error").getString("type"))
    }

    /** A fake gateway file route: serves [bytes], honours Range when [ranges], can lie about the content. */
    private class FakeGateway(val bytes: ByteArray, val ranges: Boolean = true, val cutAt: Int = -1) : SpecialistsCore.Fetch {
        val calls = ArrayList<Long>()
        override fun open(url: String, from: Long): SpecialistsCore.Response {
            calls += from
            val start = if (ranges && from > 0) from.toInt() else 0
            val end = if (cutAt in 1 until bytes.size && calls.size == 1) cutAt else bytes.size
            return SpecialistsCore.Response(if (ranges && from > 0) 206 else 200, (end - start).toLong(), null, ByteArrayInputStream(bytes.copyOfRange(start, end)))
        }
    }

    private fun decl(sha256: String = sha, bytes: Long = payload.size.toLong()) = listOf(SpecialistsCore.FileDecl("model.onnx", sha256, bytes, "http://gw/v1/experts/models/e5-small/file?name=model.onnx"))

    @Test fun installVerifiesResumesAndRefuses() {
        val lines = ArrayList<String>()
        // 1. A cut download stays a .part; the next install resumes with Range from where it stopped, then verifies.
        val root = tmp()
        val gw = FakeGateway(payload, cutAt = 100_000)
        val inst = SpecialistsCore.Installer(root, SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, gw)
        assertTrue(inst.install("e5-small", decl()) { lines += it }.contains("100000 of 300000"))
        assertEquals("", inst.install("e5-small", decl()) { lines += it })
        assertEquals(listOf(0L, 100_000L), gw.calls)
        assertTrue(lines.any { it.contains("resuming") })
        assertTrue(SpecialistsCore.installed(root, "e5-small", decl()))
        assertEquals(sha, SpecialistsCore.sha256(File(root, "e5-small/model.onnx")))
        // Installed already: nothing is fetched again.
        assertEquals("", inst.install("e5-small", decl()) { })
        assertEquals(2, gw.calls.size)
        // 2. A server without Range restarts from byte 0 and still verifies.
        val r2 = tmp(); val g2 = FakeGateway(payload, ranges = false, cutAt = 50_000)
        val i2 = SpecialistsCore.Installer(r2, SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, g2)
        i2.install("e5-small", decl()) { }
        assertEquals("", i2.install("e5-small", decl()) { })
        assertTrue(SpecialistsCore.installed(r2, "e5-small", decl()))
        // 3. A wrong sha256 is refused and the bytes are deleted.
        val r3 = tmp()
        val bad = SpecialistsCore.Installer(r3, SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, FakeGateway(payload)).install("e5-small", decl(sha256 = "0".repeat(64))) { }
        assertTrue(bad, bad.contains("sha256") && bad.contains("refused"))
        assertTrue(File(r3, "e5-small").listFiles().orEmpty().isEmpty())
        // 4. More bytes than declared are refused.
        val over = SpecialistsCore.Installer(tmp(), SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, FakeGateway(payload)).install("e5-small", decl(bytes = 1000)) { }
        assertTrue(over, over.contains("more than the declared"))
        // 5. The quota and the free space are checked before any byte.
        val g5 = FakeGateway(payload)
        val q = SpecialistsCore.Installer(tmp(), 100_000, { Long.MAX_VALUE }, g5).install("e5-small", decl()) { }
        assertTrue(q, q.contains("quota"))
        val free = SpecialistsCore.Installer(tmp(), SpecialistsCore.DEFAULT_QUOTA_BYTES, { 1_000_000L }, g5).install("e5-small", decl()) { }
        assertTrue(free, free.contains("free"))
        assertEquals(0, g5.calls.size)
        // 6. Uninstall removes the files; the row goes back to not installed.
        assertEquals("", inst.uninstall("e5-small"))
        assertTrue(!SpecialistsCore.installed(root, "e5-small", decl()))
    }

    // ---- #2217 A3 public-address fallback: mesh first, then the public c3-pvt address with the fleet bearer ----

    private val mesh = "http://c3-ml-routing-api.mesh.diegonmarcos.com:4190"
    private val pub = "https://c3-pvt.example.org/ai/ml"

    @Test fun theDoorsAreTheMeshThenThePublicAddressWithTheBearer() {
        val d = SpecialistsCore.doors("$mesh/", "$pub/", " tok ")
        assertEquals(listOf("mesh", "public"), d.map { it.name })
        assertEquals(listOf(mesh, pub), d.map { it.base })
        assertEquals(emptyMap<String, String>(), d[0].headers)
        assertEquals(mapOf("Authorization" to "Bearer tok"), d[1].headers)
        assertTrue("the bearer never reaches a log line", !d.toString().contains("tok"))
        assertEquals("no bearer filed: the mesh alone", listOf("mesh"), SpecialistsCore.doors(mesh, pub, null).map { it.name })
        assertEquals(listOf("mesh"), SpecialistsCore.doors(mesh, pub, " ").map { it.name })
        assertEquals("no public address declared", listOf("mesh"), SpecialistsCore.doors(mesh, "", "tok").map { it.name })
        assertEquals("off the mesh build: the public door alone", listOf("public"), SpecialistsCore.doors("", pub, "tok").map { it.name })
        assertTrue(SpecialistsCore.doors("", "", "tok").isEmpty())
    }

    @Test fun theNextDoorIsTriedOnlyOnTransportEdgeOrServerFailures() {
        for (c in listOf(0, -1, 301, 302, 401, 403, 500, 502, 503)) assertTrue("$c", SpecialistsCore.nextDoor(c))
        for (c in listOf(200, 206, 400, 404, 409, 416)) assertTrue("$c", !SpecialistsCore.nextDoor(c))
    }

    @Test fun aGetFallsToThePublicDoorWithTheBearerAndNotOnAnAnswer() {
        val doors = SpecialistsCore.doors(mesh, pub, "tok")
        val asked = ArrayList<Pair<String, Map<String, String>>>()
        val down = SpecialistsCore.getThrough(doors, "/v1/experts") { url, h -> asked += url to h; if (url.startsWith(mesh)) throw java.net.ConnectException("off mesh") else SpecialistsCore.Answer(200, "{}") }
        assertEquals("{}", down.body)
        assertEquals(listOf("$mesh/v1/experts" to emptyMap<String, String>(), "$pub/v1/experts" to mapOf("Authorization" to "Bearer tok")), asked)
        asked.clear()
        val signIn = SpecialistsCore.getThrough(doors, "/v1/experts") { url, h -> asked += url to h; if (url.startsWith(mesh)) SpecialistsCore.Answer(503, null) else SpecialistsCore.Answer(302, null) }
        assertEquals("the edge's sign-in redirect is no answer", null, signIn.body)
        assertEquals(2, asked.size)
        asked.clear()
        val missing = SpecialistsCore.getThrough(doors, "/v1/experts/device") { url, h -> asked += url to h; SpecialistsCore.Answer(404, null) }
        assertEquals("a 404 on the mesh is the answer: the public door is not asked", 404, missing.code)
        assertEquals(1, asked.size)
    }

    @Test fun anInstallResumesThroughThePublicDoorWhenTheMeshDrops() {
        val root = tmp()
        val opened = ArrayList<Triple<String, String?, Long>>()
        var meshUp = true
        val inner = FakeGateway(payload, cutAt = 120_000)
        val fetch = SpecialistsCore.DoorFetch({ SpecialistsCore.doors(mesh, pub, "tok") }) { url, h, from ->
            opened += Triple(url, h["Authorization"], from)
            if (url.startsWith(mesh) && !meshUp) throw java.net.ConnectException("off mesh")
            inner.open(url, from)
        }
        val files = SpecialistsCore.withUrls("", "e5-small", SpecialistsCore.files(SpecialistsCore.expert(gatewayExperts, "e5-small")!!))
        assertEquals("/v1/experts/models/e5-small/file?name=model.onnx", files.single().url)
        val inst = SpecialistsCore.Installer(root, SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, fetch)
        assertTrue(inst.install("e5-small", files) { }.contains("120000 of 300000"))
        meshUp = false
        assertEquals("", inst.install("e5-small", files) { })
        assertTrue(SpecialistsCore.installed(root, "e5-small", files))
        assertEquals(listOf(
            Triple("$mesh/v1/experts/models/e5-small/file?name=model.onnx", null, 0L),
            Triple("$mesh/v1/experts/models/e5-small/file?name=model.onnx", null, 120_000L),
            Triple("$pub/v1/experts/models/e5-small/file?name=model.onnx", "Bearer tok", 120_000L)), opened)
        val none = SpecialistsCore.DoorFetch({ emptyList() }) { _, _, _ -> error("not asked") }
        assertTrue(SpecialistsCore.Installer(tmp(), SpecialistsCore.DEFAULT_QUOTA_BYTES, { Long.MAX_VALUE }, none).install("e5-small", files) { }.contains("did not answer"))
    }

    @Test fun theQuotaSettingHoldsOnlyItsChoicesAndDefaultsTo500Mb() {
        assertEquals(500L * 1024 * 1024, SpecialistsCore.DEFAULT_QUOTA_BYTES)
        assertTrue(500L in SpecialistsCore.QUOTA_CHOICES_MB)
        assertEquals(SpecialistsCore.DEFAULT_QUOTA_BYTES, SpecialistsCore.quotaOf(null))
        assertEquals(SpecialistsCore.DEFAULT_QUOTA_BYTES, SpecialistsCore.quotaOf(123L))
        for (mb in SpecialistsCore.QUOTA_CHOICES_MB) assertEquals(mb * 1024 * 1024, SpecialistsCore.quotaOf(mb * 1024 * 1024))
        // A raised quota lets the install the default refused go through.
        val big = ByteArray(1) { 1 }
        val q = SpecialistsCore.Installer(tmp(), SpecialistsCore.quotaOf(250L * 1024 * 1024), { Long.MAX_VALUE }, FakeGateway(big))
            .install("x", listOf(SpecialistsCore.FileDecl("m", "00", 300L * 1024 * 1024, "/f"))) { }
        assertTrue(q, q.contains("quota is 250.0 MB"))
    }

    @Test fun downloadUrlsAreTheGatewaysFileRoute() {
        val u = SpecialistsCore.withUrls("http://c3-ml-routing-api.mesh.diegonmarcos.com:4190/", "e5-small", SpecialistsCore.files(SpecialistsCore.expert(gatewayExperts, "e5-small")!!))
        assertEquals("http://c3-ml-routing-api.mesh.diegonmarcos.com:4190/v1/experts/models/e5-small/file?name=model.onnx", u.single().url)
    }
}
