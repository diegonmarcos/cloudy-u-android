package com.diegonmarcos.cloudnav.maps

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The requests behind their interfaces: what is asked, of which provider, what is cached and for how long. */
class PlaceGatewayTest {
    private class Memory : SettingsStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    private class Canned(var answer: String?) : PlaceHttp {
        val asked = mutableListOf<String>()
        override suspend fun get(url: String): String? { asked += url; return answer }
        override suspend fun postForm(url: String, body: String): String? { asked += "$url $body"; return answer }
    }

    /** The fake answers at once, so the call completes before startCoroutine returns. */
    private fun <T> run(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }

    private val providers = PlaceRequests.providers(
        """[{"id":"nominatim_public","kind":["reverse","search"],"endpoint":"https://n/reverse?lat={lat}&lon={lon}","search_endpoint":"https://n/search?q={q}"},""" +
            """{"id":"overpass_public","kind":["poi"],"endpoint":"https://o/api"}]""",
    )
    private var clock = 1_000L
    private val store = Memory()
    private val http = Canned("""[{"display_name":"Berlin, Germany","lat":"52.5","lon":"13.4"}]""")
    private val gateway = PlaceGateway(providers, ProviderChoice(store, mapOf("reverse" to "nominatim_public")), { "" }, http,
        StoredSearchCache(Memory()) { clock }, 100L, "https://v/route")

    @Test fun `a search is bounded by the scope, then answered from the cache until it is too old`() {
        val hits = run { gateway.search("Ber lin", 52.0, 13.0, radiusKm = 111.0) }
        assertEquals("Berlin", hits.single().title)
        assertTrue(http.asked.single().startsWith("https://n/search?q=Ber+lin&viewbox="), http.asked.single())
        assertEquals(hits, run { gateway.search("Ber lin", 52.0, 13.0, radiusKm = 111.0) })
        assertEquals(1, http.asked.size)
        clock += 101
        run { gateway.search("Ber lin", 52.0, 13.0, radiusKm = 111.0) }
        assertEquals(2, http.asked.size)
    }

    @Test fun `a failure is not cached`() {
        http.answer = null
        assertTrue(run { gateway.search("x") }.isEmpty())
        assertTrue(run { gateway.search("x") }.isEmpty())
        assertEquals(2, http.asked.size)
    }

    @Test fun `places of a kind are asked of Overpass, a reverse of the chosen provider`() {
        http.answer = """{"elements":[{"lat":1.0,"lon":2.0,"tags":{"name":"Uno","amenity":"bar"}}]}"""
        assertEquals("Uno", run { gateway.poi("amenity=bar", 0.0, 1.0, 2.0, 3.0) }.single().title)
        assertTrue(http.asked.single().startsWith("https://o/api data=%5Bout%3Ajson%5D"), http.asked.single())
        assertNull(PlaceRequests.poiBody("amenity", 0.0, 0.0, 0.0, 0.0, 1))
        run { gateway.reverse(1.5, 2.5) }
        assertEquals("https://n/reverse?lat=1.5&lon=2.5", http.asked.last())
        store.put("active_reverse", "gone")
        assertNull(run { gateway.reverse(1.5, 2.5) })
    }

    @Test fun `one stop has no route`() {
        assertNull(run { gateway.route(RouteMode("car", "car", "", "valhalla", "auto", 50.0, false), listOf(doubleArrayOf(0.0, 0.0))) })
        assertTrue(http.asked.isEmpty())
    }
}
