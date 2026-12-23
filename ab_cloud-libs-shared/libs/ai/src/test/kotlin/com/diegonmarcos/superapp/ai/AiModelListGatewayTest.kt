package com.diegonmarcos.superapp.ai

import com.diegonmarcos.superapp.modelcatalogue.CatalogueFetch
import com.diegonmarcos.superapp.modelcatalogue.CatalogueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2217 A5 (catalogue readers): the Model Catalogue's live search reads the C3 ML Routing gateway's copy of the model list (GET /v1/models
 * on the mesh) first and the declared public list only when the gateway leaves nothing; the gateway's own local/ experts are never
 * offered as models to pick.
 */
class AiModelListGatewayTest {
    private val gw = "http://c3-ml-routing-api.mesh.example:4190"
    private val public = "https://public.example/api/v1/models"

    private val list = """{"data":[
      {"id":"acme/chat-one","name":"Acme: Chat One","context_length":128000,"architecture":{"input_modalities":["text"],"output_modalities":["text"]},"pricing":{"prompt":"0.000001","completion":"0.000004"}},
      {"id":"other/voice-1","name":"Other: Voice 1","context_length":32000,"architecture":{"input_modalities":["text","audio"],"output_modalities":["text","audio"]},"pricing":{"prompt":"0.000002","completion":"0.00001"}}
    ]}"""
    private val local = """{"id":"local/e5-small","name":"E5 small (C3 local, lite)","pricing":{"prompt":"0","completion":"0"}}"""
    private val gatewayList = list.replace("\n    ]}", ",\n      $local\n    ]}")
    private val onlyLocal = """{"data":[$local],"c3":{"catalogue":"unavailable"}}"""

    private class Store : CatalogueStore {
        val map = HashMap<String, CatalogueStore.Entry>()
        override fun get(key: String) = map[key]
        override fun put(key: String, body: String, at: Long) { map[key] = CatalogueStore.Entry(body, at) }
    }

    @Test fun theSourcesAreTheGatewayThenThePublicList() {
        assertEquals(listOf("$gw/v1/models", public), AiModelSearch.sources("$gw/", public))
        assertEquals(listOf(public), AiModelSearch.sources("", public))
        assertEquals(listOf(public), AiModelSearch.sources("  ", public))
    }

    @Test fun theGatewaysLocalExpertsAreNotModelsToPick() {
        assertTrue(gatewayList.contains("local/e5-small"))
        assertEquals(listOf("acme/chat-one", "other/voice-1"), AiModelSearch.parseLive(gatewayList).map { it.id })
        assertTrue(AiModelSearch.parseLive(onlyLocal).isEmpty())
    }

    @Test fun theGatewayAnswersFirstAndThePublicListIsNotAsked() {
        val asked = ArrayList<String>()
        val store = Store()
        val cache = AiModelListCache(public, 60_000, CatalogueFetch { url -> asked += url; if (url.startsWith(gw)) gatewayList else error("not asked") },
            store, emptyMap(), AiModelSearch.sources(gw, public)) { 5L }
        assertEquals(listOf("acme/chat-one", "other/voice-1"), cache.get()!!.map { it.id })
        assertEquals(listOf("$gw/v1/models"), asked)
        assertEquals(5L, store.map.getValue(AiModelListCache.KEY).at)
    }

    @Test fun thePublicListAnswersWhenTheGatewayCannot() {
        for ((why, gwAnswer) in listOf<Pair<String, () -> String?>>(
                "the gateway unreachable (or its cleartext read refused)" to { throw java.net.ConnectException("refused") },
                "no answer" to { null },
                "only its local experts (its OpenRouter cache unavailable)" to { onlyLocal },
                "not a list" to { "<html>bad gateway</html>" })) {
            val asked = ArrayList<String>()
            val cache = AiModelListCache(public, 60_000, CatalogueFetch { url -> asked += url; if (url.startsWith(gw)) gwAnswer() else list },
                Store(), emptyMap(), AiModelSearch.sources(gw, public)) { 5L }
            assertEquals(why, listOf("acme/chat-one", "other/voice-1"), cache.get()!!.map { it.id })
            assertEquals(why, listOf("$gw/v1/models", public), asked)
        }
    }

    @Test fun everySourceFailingAnswersTheStaleCopyElseNull() {
        var now = 0L
        var up = true
        val store = Store()
        val cache = AiModelListCache(public, 60_000, CatalogueFetch { url -> if (!up) null else if (url.startsWith(gw)) gatewayList else list },
            store, emptyMap(), AiModelSearch.sources(gw, public)) { now }
        assertEquals(2, cache.get()!!.size)
        up = false
        now = 120_000
        assertEquals("the stale copy, its local experts still dropped", listOf("acme/chat-one", "other/voice-1"), cache.get()!!.map { it.id })
        val none = AiModelListCache(public, 60_000, CatalogueFetch { null }, Store(), emptyMap(), AiModelSearch.sources(gw, public)) { 0L }
        assertNull(none.get())
    }

    @Test fun theDefaultSourceIsTheDeclaredUrlAlone() {
        val asked = ArrayList<String>()
        AiModelListCache(public, 60_000, CatalogueFetch { url -> asked += url; list }, Store()) { 1L }.get()
        assertEquals(listOf(public), asked)
    }
}
