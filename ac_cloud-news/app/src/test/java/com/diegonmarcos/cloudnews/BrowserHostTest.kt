package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the page's engine over the real data files, with a browser made of maps. */
class BrowserHostTest {
    private class Door(val replies: (String) -> Pair<Int, String>) : BrowserDoor {
        val kv = mutableMapOf<String, String>()
        val secrets = mutableMapOf<String, String>()
        val asked = mutableListOf<String>()
        override suspend fun request(url: String, method: String, bearer: String?, body: String?, session: Boolean): Pair<Int, String> {
            asked += url
            return replies(url)
        }
        override fun read(key: String) = kv[key]
        override fun write(key: String, value: String) { kv[key] = value }
        override fun secret(name: String) = secrets[name].orEmpty()
        override fun setSecret(name: String, value: String) { if (value.isBlank()) secrets.remove(name) else secrets[name] = value }
        override fun doc(name: String) = if (name == "news-base") "https://news.test" else File("../data/$name.json").readText()
        override fun open(url: String) = Unit
        override fun now() = 1_000_000L
        override suspend fun picture(url: String, minSide: Int): ImageBitmap? = null
    }

    private fun host(door: Door) = BrowserHost(door, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `refresh reads the news service and articles answers from it, newest first`() = runBlocking {
        val door = Door { url ->
            if ("/articles?" in url) {
                200 to """{"articles":[{"url":"https://a.test/1","title":"one","seendate":"20261229T000000Z"},{"url":"https://a.test/2","title":"two","seendate":"20261230T000000Z"}]}"""
            } else {
                200 to "{}"
            }
        }
        val host = host(door)
        host.call("refresh")
        val answer = host.call("articles", "", "10")
        assertTrue(answer, answer.indexOf("two") in 0 until answer.indexOf("one"))
        assertTrue(door.asked.all { it.startsWith("https://news.test/") })
        assertTrue(host.call("refreshStatus").contains("\"failed\":0"))
    }

    @Test
    fun `a site that refuses the page is reported, not shown as empty`() = runBlocking {
        val host = host(Door { -1 to "TypeError" })
        host.call("refresh")
        assertTrue(host.call("refreshStatus").contains("refuses cross-site pages"))
    }

    @Test
    fun `topics, saved items and settings are kept`() = runBlocking {
        val door = Door { 200 to "{}" }
        val host = host(door)
        assertEquals("""{"topic":""}""", host.call("addTopic", "space", "Space"))
        assertEquals("""{"topic":"topic already exists"}""", host.call("addTopic", "space", "Space"))
        assertTrue(host.call("topics").contains("\"space\""))
        host.call("removeTopic", "space")
        assertFalse(host.call("topics").contains("\"space\""))
        val article = """{"url":"https://a.test/1","title":"one"}"""
        assertEquals("""{"saved":true}""", host.call("toggleSaved", article))
        assertEquals("""{"saved":false}""", host.call("toggleSaved", article))
        host.configure("apifySetToken", "cloud", "t0ken")
        assertTrue(apifySettingsOf(host.configure("apifyConfig")).backends.first { it.id == "cloud" }.hasToken)
        assertFalse(door.kv.values.any { "t0ken" in it })
    }

    @Test
    fun `media fetches stay on YouTube`() {
        val host = host(Door { 200 to "x" })
        assertTrue(runCatching { runBlocking { host.fetch("https://evil.test/feed", false) } }.isFailure)
    }
}
