package com.diegonmarcos.clouddrive

import com.diegonmarcos.clouddrive.sync.AutoCommitDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 A5 (Drive) the auto-commit picker's model list: the C3 ML Routing gateway's catalogue first, without the gateway's own
 * local experts, and the public list only when the gateway leaves nothing; the two gateways (C3 ML Routing for the list, my-ai-api for the commit message ask) are the only cleartext mesh hosts.
 */
class AutoCommitModelsTest {
    private var publicAsked = 0
    private val public = { publicAsked++; listOf("openai/gpt-4o-mini", "public/only") }

    @Test fun theGatewaysCatalogueComesFirstWithoutItsLocalExperts() {
        val ids = AutoCommitDrive.liveIds({ listOf("anthropic/claude-sonnet-4.5", "local/e5-small", "openai/gpt-4o-mini", "local/lang-detect") }, public)
        assertEquals(listOf("anthropic/claude-sonnet-4.5", "openai/gpt-4o-mini"), ids)
        assertEquals("the public list is not read when the gateway answered", 0, publicAsked)
    }

    @Test fun thePublicListAnswersWhenTheGatewayLeavesNothing() {
        for ((why, gateway) in listOf<Pair<String, () -> List<String>>>(
                "only local experts (its OpenRouter cache unavailable)" to { listOf("local/e5-small") },
                "an empty list (unreachable, not declared)" to { emptyList() },
                "a throw" to { throw java.net.ConnectException("refused") })) {
            publicAsked = 0
            assertEquals(why, listOf("openai/gpt-4o-mini", "public/only"), AutoCommitDrive.liveIds(gateway, public))
            assertEquals(why, 1, publicAsked)
        }
        assertEquals(emptyList<String>(), AutoCommitDrive.liveIds({ emptyList() }, { throw IllegalStateException("offline") }))
    }

    @Test fun theTwoGatewayHostsAreTheOnlyCleartextMeshHosts() {
        val nsc = listOf("src/main/res/xml/network_security_config.xml", "app/src/main/res/xml/network_security_config.xml").map { File(it) }.first { it.exists() }.readText()
        assertTrue(nsc.contains("<base-config cleartextTrafficPermitted=\"false\">"))
        val hosts = Regex("<domain includeSubdomains=\"false\">([^<]+)</domain>").findAll(nsc).map { it.groupValues[1] }.toList()
        assertEquals(listOf("c3-ml-routing-api.mesh.diegonmarcos.com", "my-ai-api.mesh.diegonmarcos.com", "localhost", "127.0.0.1"), hosts)
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map { File(it) }.first { it.exists() }.readText()
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
    }
}
