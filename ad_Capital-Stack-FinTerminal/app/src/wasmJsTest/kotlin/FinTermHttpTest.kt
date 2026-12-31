package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetIOException
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** #2490 the browser's GET and POST go through the fleet's web HTTP seam, to the address they were given, with no credential. */
class FinTermHttpTest {
    private fun install(): FixtureAppPlatform = FixtureAppPlatform(
        mapOf("https://src.example/a" to FleetReply(200, "body"), "https://src.example/big" to FleetReply(200, "123456"), "https://src.example/gone" to FleetReply(404, "")),
    ).also { FleetPlatform.install(it) }

    @Test
    fun aDeclaredAddressIsAskedAsItIs() = runTest {
        val platform = install()
        assertEquals("body", platformHttp(1000).send("https://src.example/a", mapOf("User-Agent" to "x", "apikey" to "k"), null))
        val sent = platform.requests.single()
        assertEquals("GET", sent.method)
        assertEquals(mapOf("apikey" to "k"), sent.headers)
        assertNull(sent.bearer)
        assertTrue(sent.anonymous)
    }

    @Test
    fun aFailedOrTooLargeAnswerThrows() = runTest {
        install()
        assertFailsWith<FleetIOException> { platformHttp(1000).get("https://src.example/gone") }
        assertFailsWith<FleetIOException> { platformHttp(3).get("https://src.example/big") }
        assertFailsWith<FleetIOException> { platformMeshHttp(1, 1, emptySet()).get("https://src.example/unknown") }
    }
}
