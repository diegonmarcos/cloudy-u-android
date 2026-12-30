package com.diegonmarcos.cloudnews

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 Configs in Compose keeps every group, field, action and word of the page's Configs, and every stored key. */
class ConfigsTabParityTest {
    private val page = File("src/main/assets/news.html").readText()
    private val words = listOf("news.html", "sources-ui.js", "media-ui.js").joinToString("") { File("src/main/assets/$it").readText() }
        .replace("\\'", "'")
    private val screen = File("src/commonMain/kotlin/com/diegonmarcos/cloudnews/ConfigsScreen.kt").readText()
    private val declared = File("../data/source-decl.json").readText()

    @Test fun `every word of the page's Configs is in the shared text`() {
        with(ConfigText) {
            listOf(
                MEDIA_INTRO, APIFY_INTRO, EVENTS_INTRO, APPEARANCE, APPEARANCE_NOTE, SOURCE, SOURCE_NOTE, PRIVACY, NO_SOURCES, MESH, TOPICS,
                TOPICS_NOTE, LABEL, LABEL_HINT, QUERY, QUERY_HINT, ADD_TOPIC, ENTER_QUERY, ADD_FAILED, UPDATE_FAILED, REMOVE_FAILED, REMOVE,
                NO_TOPICS, DEMO, DEMO_NOTE, DEMO_ON, DEMO_IS_OFF, API, BASE_URL, REFRESH_SECONDS, MAX_ARTICLES, SAVE, SAVED, SAVE_FAILED,
                REFRESH_NOW, STATUS, REFRESHING, LAST_FETCH, IMAGES, IMAGES_NOTE, IMAGES_FAIL_NOTE, SHOW_IMAGES, APIFY, DIRECT, NONE_DECLARED,
                DEFAULT, IGNORED, RUN_ON, ABOUT_CLOUDFLARE, ABOUT_SELF, ABOUT_APIFY, WORKER_URL, ACCOUNT_ID, ACCOUNT_HINT, FLEET_BEARER,
                API_TOKEN, WORKER_TOKEN, CF_TOKEN, APIFY_TOKEN, SAVED_ENCRYPTED, STORED, NOTHING_STORED, CLEAR, APIFY_SOURCES, KEY_TITLE,
                KEY_NOTE, KEY_STORED, NO_KEY, KEY_HINT,
            ).forEach { assertTrue("the page has no \"$it\"", words.contains(it)) }
            (THEMES + DEMO_MODES + CF_MODES).forEach { (_, label) -> assertTrue(label, words.contains(label)) }
        }
    }

    @Test fun `every control of the page's Configs has its place in the screen`() {
        val parts = mapOf(
            "sd-media-mount" to "DeclaredSources(host, \"media\"", "media-key-mount" to "\"setKey\"", "sd-apify-mount" to "ApifyConfigs(",
            "theme-toggle" to "ConfigText.THEMES", "source-list" to "\"setSource\"", "sd-news-mount" to "DeclaredSources(host, \"news\"",
            "configs-topics-error-mount" to "ADD_FAILED", "topics-add-label" to "LABEL_HINT", "topics-add-query" to "QUERY_HINT",
            "topics-add-btn" to "\"addTopic\"", "topics-list" to "\"removeTopic\"", "demo-mode-toggle" to "ConfigText.DEMO_MODES",
            "demo-mode-status" to "host.status(", "cfg-base" to "BASE_URL", "cfg-refresh-seconds" to "REFRESH_SECONDS",
            "cfg-max-articles" to "MAX_ARTICLES", "cfg-save-btn" to "\"setConfig\"", "cfg-save-result" to "message", "cfg-refresh-now-btn" to "REFRESH_NOW",
            "cfg-refresh-status" to "s.messages", "cfg-images-toggle" to "SHOW_IMAGES", "ef-configs-mount" to "DeclaredSources(host, \"events\"",
            "configs-error-mount" to "LOAD_FAILED",
        )
        val tab = page.substringAfter("id=\"tab-configs\"").substringBefore("</section>")
        assertEquals(parts.keys, Regex("id=\"([a-z-]+)\"").findAll(tab).map { it.groupValues[1] }.toSet())
        parts.values.forEach { assertTrue("the screen has no $it", screen.contains(it)) }
        // every settings method of the bridge the page's Configs calls
        val calls = Regex("bcall\\('(apify[A-Za-z]+|setKey)'").findAll(words).map { it.groupValues[1] }.toSet() - "apifyStart"
        calls.forEach { assertTrue("no call $it", screen.contains("\"$it\"")) }
        listOf("setTopicEnabled", "topics", "config", "refresh", "refreshStatus", "sources", "activeSource").forEach { assertTrue(it, screen.contains("\"$it\"")) }
    }

    @Test fun `the declaration and the switches read as sources-decl reads them`() {
        val d = parseSourceDecls(declared)
        assertTrue(d.errors.toString(), d.errors.isEmpty())
        assertEquals(setOf("media", "events", "news"), d.sources.map { it.area }.toSet())
        val bad = parseSourceDecls("""{"sources":[{"id":"a","area":"x","method":"direct"},{"id":"b","area":"news","method":"apify"},{"id":"c","area":"news","method":"direct"},{"id":"c","area":"news","method":"direct"}]}""")
        assertEquals(1, bad.sources.size)
        assertEquals(3, bad.errors.size)
        val row = d.sources.first { it.enabled }
        val off = sourceSwitched(null, row.id, false)
        assertFalse(sourceOffered(d, off, row.area, row.id))
        assertTrue(sourceOffered(d, off, row.area, "undeclared"))
        val both = sourceActorSet(off, row.id, "me/actor")
        assertEquals("me/actor", sourceActor(both, row.id))
        assertFalse(sourceOn(both, row))
        assertEquals("", sourceActor(sourceActorSet(both, row.id, ""), row.id))
    }

    @Test fun `the stored choices move under the same keys, once, without overwriting`() = runBlocking {
        val old = PageStorage.KEYS.associateWith { "old $it" }
        val now = mutableMapOf(FeedKeys.DEMO to "off")
        val store = object : PageKeys {
            override suspend fun stored(key: String) = now[key]
            override suspend fun store(key: String, value: String) { now[key] = value }
        }
        PageStorage.copy({ old[it] }, store)
        assertEquals(old + (FeedKeys.DEMO to "off"), now)
        assertEquals(listOf("cn.theme", "cn.imagesEnabled", "cn.feedView", "cn.demoMode", "cn.recentChannels", "ef.prefs", "ef.skipped", "sd.prefs"), PageStorage.KEYS)
        // every key the page writes is one that moves
        Regex("'((?:cn|ef|sd)\\.[A-Za-z]+)'").findAll(words + File("src/main/assets/events-core.js").readText()).map { it.groupValues[1] }.toSet()
            .forEach { assertTrue("$it stays behind", it in PageStorage.KEYS) }
        assertTrue(PageStorage.dark(null, false))
        assertFalse(PageStorage.dark("system", false))
        assertTrue(PageStorage.images(null))
        assertFalse(PageStorage.images("0"))
    }

    @Test fun `saving and the run status read the engine's answers`() {
        assertEquals("""{"base":"https://x","refreshSeconds":60,"maxArticles":50}""", configJson(" https://x ", "", "0"))
        assertEquals(null, refusal("""{"ok":true,"error":""}"""))
        assertEquals("a token has no spaces", refusal("""{"ok":false,"error":"a token has no spaces"}"""))
        assertEquals("idle — ok 2, failed 0", runStatusOf("""{"ok":2,"messages":["a"]}""").line)
        assertEquals("refreshing…", runStatusOf("""{"running":true}""").line)
    }
}
