package helium314.keyboard.latin

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1477 an id the routing table shipped and the provider stopped serving resolves to its declared successor
 * (keyboard_ai providers.<id>.retired), so a stored pick never sends a dead id; any other id is left alone.
 */
class AiRouterRetiredTest {

    private fun provider(retired: Map<String, String>) =
        AiRouter.Provider("openrouter", "OpenRouter", "https://x", true, "a/default", emptyList(), null, null, retired)

    @Test fun `a retired id resolves to its successor, any other id to itself`() {
        val p = provider(mapOf("old/model" to "new/model"))
        assertEquals("new/model", p.resolve("old/model"))
        assertEquals("other/model", p.resolve("other/model"))
        assertEquals("x", provider(emptyMap()).resolve("x"))
    }

    @Test fun `every declared successor is a row of the table and no retired id still is`() {
        val ai = JSONObject(File("../../build.json").readText()).getJSONObject("keyboard_ai").getJSONObject("providers")
        for (pid in ai.keys()) {
            val p = ai.getJSONObject(pid)
            val rows = p.getJSONArray("models").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
            val r = p.optJSONObject("retired") ?: continue
            for (old in r.keys()) {
                assertTrue("$pid $old is retired and still a row", old !in rows)
                assertTrue("$pid $old: its successor is a row", r.getJSONObject(old).getString("successor") in rows)
                assertTrue("$pid $old: the retirement says why", r.getJSONObject(old).getString("why").isNotBlank())
            }
        }
    }

    @Test fun `model resolves the stored id through the provider`() {
        val src = File("src/main/java/helium314/keyboard/latin/AiRouter.kt").readText()
        assertTrue(src.contains("p.resolve(context.prefs().getString(Settings.PREF_AI_MODEL_PREFIX + p.id, p.defaultModel)"))
    }
}
