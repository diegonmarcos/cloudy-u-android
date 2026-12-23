package com.diegonmarcos.cloudsuperintel.specialists

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * #2217 A3 the on-device e5-small embedder is the gateway's (src/models.rs E5 run_ids): each input cut at max_tokens
 * (the cut drops the tail, `</s>` included), zero-padded to the longest, mean pooling over the mask, L2 normalisation in
 * float32; the nlp/embed route answers the gateway's shape ({model, dimensions, tokens, vectors}) and its refusals; a
 * tokenizer.json that is not the canary's is refused before any session is built (fail closed). The ONNX session itself
 * runs on the phone only (onnxruntime-android has no JVM natives here).
 */
class SpecialistsE5EmbedderTest {
    @Test fun eachInputIsCutAtMaxTokensAndPaddedToTheLongest() {
        val x = E5Embedder.inputs(listOf(intArrayOf(0, 5, 6, 7, 2), intArrayOf(0, 9, 2)), 4)
        assertEquals(2, x.batch); assertEquals(4, x.seq)
        assertArrayEquals(longArrayOf(0, 5, 6, 7, 0, 9, 2, 0), x.ids)   // the first lost its tail (</s> included), as run_ids
        assertArrayEquals(longArrayOf(1, 1, 1, 1, 1, 1, 1, 0), x.mask)
        assertEquals(4 + 3, x.tokens)
        val one = E5Embedder.inputs(listOf(IntArray(700) { it }), E5Embedder.MAX_TOKENS)
        assertEquals(512, one.seq); assertEquals(512, one.tokens)
        assertEquals(1, E5Embedder.inputs(listOf(IntArray(0)), 512).seq)   // at least one column, as the gateway
    }

    @Test fun poolingIsTheMaskedMeanThenAUnitVector() {
        // batch 2, seq 2, hidden 2: the second row of input 1 is padding and must not count
        val data = floatArrayOf(3f, 0f, 1f, 4f, 6f, 8f, 100f, 100f)
        val v = E5Embedder.pool(data, 2, 2, 2, longArrayOf(1, 1, 1, 0))
        assertArrayEquals(floatArrayOf(2f / kotlin.math.sqrt(8f), 2f / kotlin.math.sqrt(8f)), v[0], 1e-6f)
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), v[1], 1e-6f)
        for (x in v) assertEquals(1f, x.fold(0f) { a, b -> a + b * b }, 1e-5f)
        // a zero vector stays finite (norm floored at 1e-12)
        assertTrue(E5Embedder.pool(FloatArray(2), 1, 1, 2, longArrayOf(1)).single().all { it == 0f })
    }

    private class Fake(private val dims: Int = 384) : SpecialistsCore.TextEmbedder {
        val calls = ArrayList<List<String>>()
        override fun embed(texts: List<String>): Pair<List<FloatArray>, Int> {
            calls += texts
            return texts.map { t -> FloatArray(dims) { if (it == 0) 1f else 0f }.also { it[1] = t.length / 1000f } } to texts.sumOf { it.length }
        }
    }

    private fun route(body: JSONObject, e: SpecialistsCore.Embedder?) = JSONObject(SpecialistsCore.route(body.toString(), null, "r-1", { 5L }, e))

    private fun embed(texts: Any?, model: Any? = null) = JSONObject().put("task", "nlp/embed").put("payload", JSONObject().apply {
        if (texts != null) put("texts", texts)
        if (model != null) put("model", model)
    })

    @Test fun theEmbedRouteAnswersTheGatewaysShape() {
        val f = Fake()
        val o = route(embed(JSONArray().put("query: hola").put("passage: adios")), { f })
        assertEquals("nlp/embed", o.getString("task"))
        assertEquals("device:si", o.getString("route_taken"))
        assertEquals(0.0, o.getDouble("cost_usd"), 0.0)
        assertEquals("r-1", o.getString("request_id"))
        val r = o.getJSONObject("result")
        assertEquals("local/e5-small", r.getString("model"))
        assertEquals(384, r.getInt("dimensions"))
        assertEquals("query: hola".length + "passage: adios".length, r.getInt("tokens"))
        val vs = r.getJSONArray("vectors")
        assertEquals(2, vs.length()); assertEquals(384, vs.getJSONArray(0).length())
        assertEquals(1.0, vs.getJSONArray(0).getDouble(0), 0.0)
        assertEquals(listOf(listOf("query: hola", "passage: adios")), f.calls)
        assertEquals("local/e5-small", route(embed(JSONArray().put("x"), "local/e5-small"), { f }).getJSONObject("result").getString("model"))
    }

    private fun errorOf(o: JSONObject) = o.getJSONObject("error")

    @Test fun theEmbedRouteRefusesAsTheGatewayDoes() {
        val f = Fake()
        for (bad in listOf(null, JSONArray(), JSONArray().put(1), "text", JSONArray().put("a").put(JSONObject.NULL)))
            assertEquals("texts $bad", "bad_request", errorOf(route(embed(bad), { f })).getString("type"))
        assertEquals("bad_request", errorOf(route(embed(JSONArray().put("a"), 7), { f })).getString("type"))
        val many = JSONArray().apply { repeat(SpecialistsCore.MAX_EMBED_INPUTS + 1) { put("t$it") } }
        assertEquals("bad_request", errorOf(route(embed(many), { f })).getString("type"))
        assertTrue(f.calls.isEmpty())
        // another model is the gateway's (bge-m3 is proxied there)
        val other = errorOf(route(embed(JSONArray().put("a"), "baai/bge-m3"), { f }))
        assertEquals("expert_not_installed", other.getString("type")); assertEquals("baai/bge-m3", other.getString("expert"))
        // not installed, no embedder at all, a load that fails, an inference that fails
        for (e in listOf<SpecialistsCore.Embedder?>(null, SpecialistsCore.Embedder { null })) {
            val n = errorOf(route(embed(JSONArray().put("a")), e))
            assertEquals("expert_not_installed", n.getString("type")); assertEquals("e5-small", n.getString("expert"))
        }
        val broken = errorOf(route(embed(JSONArray().put("a")), { throw IllegalStateException("tokenizer self-check failed") }))
        assertEquals("expert_not_installed", broken.getString("type"))
        assertTrue(broken.getString("message"), broken.getString("message").contains("tokenizer self-check failed"))
        val crash = object : SpecialistsCore.TextEmbedder { override fun embed(texts: List<String>): Pair<List<FloatArray>, Int> = throw OutOfMemoryError() }
        assertEquals("internal", errorOf(route(embed(JSONArray().put("a")), { crash })).getString("type"))
    }

    @Test fun aTokenizerThatIsNotTheCanariesIsRefusedBeforeAnySession() {
        val dir = Files.createTempDirectory("e5").toFile()
        try {
            File(dir, "tokenizer.json").writeText("{}")
            val e = runCatching { E5Embedder.checkedTokenizer(dir) }.exceptionOrNull()
            assertTrue("$e", e is IllegalStateException && e.message!!.contains("the canary belongs to ${E5CanaryData.TOKENIZER_SHA256}"))
            // the real file, with a canary whose ids are not the tokenizer's: refused by the self-check
            File(dir, "tokenizer.json").writeBytes(SpecialistsE5TokenizerTest.tokenizerBytes)
            assertEquals(250_002, E5Embedder.checkedTokenizer(dir).vocabSize)
            val wrong = JSONObject(E5CanaryData.JSON).also { c -> c.getJSONArray("cases").getJSONObject(0).getJSONArray("ids").put(1, 7) }.toString()
            val s = runCatching { E5Embedder.checkedTokenizer(dir, wrong) }.exceptionOrNull()
            assertTrue("$s", s is IllegalStateException && s.message!!.contains("tokenizer self-check failed: canary 0"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
