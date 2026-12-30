package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ContainersSource
import com.diegonmarcos.cloudc3.pages.FleetLive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** #2496 when the API cannot answer, the declaration shown is the published one, not only the copy built into the app. */
class NotDeclared2496Test {
    private val down = object : FleetLive {
        override suspend fun get(path: String) = FleetLive.Result.Failed("NETWORK: mesh x: NETWORK Could not reach | public: NO_TOKEN")
        override fun thisPhoneStorage(): String? = null
    }

    @Test
    fun `the published declaration replaces the built-in copy, and a container it names is declared`() = runBlocking {
        val built = File(FleetFixtures.moduleDir(), "data/containers_declared.json").readText()
        // the published copy: the built-in one with a container renamed since the build
        val published = built.replace("\"cloudflared\"", "\"cloudflared-since\"")
        assertNull(ContainersSource.refresh(down, published = { published }))
        assertEquals("oci-apps", ContainersSource.current().entry("cloudflared-since")?.host)
        assertEquals("the published copy", ContainersSource.status?.via)
    }
}
