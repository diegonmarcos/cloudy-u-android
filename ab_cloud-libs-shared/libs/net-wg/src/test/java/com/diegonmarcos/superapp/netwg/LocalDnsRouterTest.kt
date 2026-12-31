package com.diegonmarcos.superapp.netwg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalDnsRouterTest {
    private val spec = LocalDnsRouter.parse(
        """{"address":["10.255.255.53"],"zones":["app","mesh.example.org"],"timeoutMs":800,
            "chain":[{"ip":"10.0.0.1","mesh":true},{"ip":"192.0.2.1","tls":"dot.example"},{"ip":"192.0.2.2"}]}""",
    )!!

    private fun query(name: String): ByteArray = byteArrayOf(7, 9, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
        name.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() }.toByteArray() + byteArrayOf(0, 0, 1, 0, 1)

    private fun reply(q: ByteArray, rcode: Int) = q.copyOf().also { it[2] = 0x81.toByte(); it[3] = (0x80 or rcode).toByte() }

    private fun walk(name: String, answers: Map<String, Int?>): Pair<List<String>, String> {
        val asked = ArrayList<String>()
        val (_, route) = LocalDnsRouter.resolve(spec, query(name)) { s, q, _ -> asked.add(s.ip); answers[s.ip]?.let { reply(q, it) } }
        return asked to route
    }

    @Test fun publicNameFallsBackOnTimeoutAndServfail() {
        assertEquals(listOf("10.0.0.1", "192.0.2.1", "192.0.2.2") to "plain 192.0.2.2", walk("ghcr.io", mapOf("192.0.2.1" to 2, "192.0.2.2" to 0)))
        assertEquals(listOf("10.0.0.1") to "mesh 10.0.0.1", walk("ghcr.io", mapOf("10.0.0.1" to 3)))
    }

    @Test fun meshNameNeverLeavesTheMesh() {
        assertEquals(listOf("10.0.0.1") to "none", walk("a.mesh.example.org", mapOf("192.0.2.1" to 0)))
    }

    @Test fun nameAndOffSpecs() {
        assertEquals("ghcr.io", LocalDnsRouter.queryName(query("ghcr.io")))
        assertNull(LocalDnsRouter.parse(""))
        assertNull(LocalDnsRouter.parse("""{"address":["10.255.255.53"],"zones":[],"chain":[]}"""))
    }
}
