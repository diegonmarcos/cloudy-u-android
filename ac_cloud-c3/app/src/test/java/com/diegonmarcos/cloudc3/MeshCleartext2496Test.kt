package com.diegonmarcos.cloudc3

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2496 a mesh name missing from the cleartext allowlist reads "unreachable" on the phone however healthy the service is. */
class MeshCleartext2496Test {
    @Test
    fun `the mesh hosts Cloud C3 reads over plain http are allowed`() {
        val nsc = File(FleetFixtures.moduleDir(), "app/src/main/res/xml/network_security_config.xml").readText()
        for (s in listOf("c3-infra-api", "am-api", "git-proxy-api", "ntfy", "c3-services-mcp")) assertTrue(s, ">$s.mesh.diegonmarcos.com<" in nsc)
    }
}
