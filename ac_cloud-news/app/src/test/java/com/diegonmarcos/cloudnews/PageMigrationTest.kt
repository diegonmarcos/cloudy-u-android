package com.diegonmarcos.cloudnews

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2490 a phone that kept its choices in the retired page (the step-2 store) loses none of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PageMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences(ChoiceStore.STORE, Context.MODE_PRIVATE)

    private val page = mapOf(
        "cn.theme" to "light", "cn.imagesEnabled" to "0", "cn.feedView" to "tweets", "cn.demoMode" to "off",
        "cn.recentChannels" to """{"bbc-world":["technology"]}""",
        "ef.prefs" to """{"city":"paris"}""", "ef.skipped" to """{"e1":true}""", "sd.prefs" to """{"enabled":{"ra":"true"},"actors":{}}""",
    )
    private var opened = 0
    private var closed = 0

    private fun open(values: Map<String, String>): suspend () -> PageStore? = {
        opened++
        object : PageStore {
            override suspend fun get(key: String) = values[key]
            override fun close() { closed++ }
        }
    }

    @Before fun clear() { prefs.edit().clear().commit() }

    @Test
    fun `every choice of the page store is copied once, under its own key`() = runBlocking {
        assertEquals(PageStorage.KEYS.toSet(), page.keys)
        var reported = -1
        val store = ChoiceStore(prefs, open(page)) { reported = it }
        page.forEach { (key, value) -> assertEquals(key, value, store.stored(key)) }
        assertEquals(page.size, reported)
        assertTrue(prefs.getBoolean(ChoiceStore.COPIED, false))
        ChoiceStore(prefs, open(page)).stored("cn.theme")
        assertEquals(1, opened)
        assertEquals(1, closed)
    }

    @Test
    fun `a page that did not open is tried again at the next start and never overwrites a newer choice`() = runBlocking {
        val failed = ChoiceStore(prefs, { null })
        failed.store("cn.theme", "system")
        assertTrue(!prefs.getBoolean(ChoiceStore.COPIED, false))
        val next = ChoiceStore(prefs, open(page))
        assertEquals("system", next.stored("cn.theme"))
        assertEquals("tweets", next.stored("cn.feedView"))
    }
}
