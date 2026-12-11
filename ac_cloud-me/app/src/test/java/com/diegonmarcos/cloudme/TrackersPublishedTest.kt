package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2089 the Pers > Trackers datasets on Cloud Me's fleet IPC route (TrackersDebugApiProvider.kt, TrackersPublished): the declaration of
 * build.json::ui.published_datasets answers `trackers/index` and `trackers/<id>` for nav, health, money and media, each with its real bundled
 * asset. Mutations: test/test-trackers-2089.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackersPublishedTest {
    private val decl = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("published_datasets")
    private fun asset(a: String) = runCatching { BuroLlcTestData.text("data/trackers/$a") }.getOrElse { BuroLlcTestData.text("data/health/$a") }

    @Test fun `the four datasets are declared in order on the trackers group`() {
        assertEquals("trackers", TrackersPublished.group(decl))
        assertEquals(listOf("nav", "health", "money", "media"), TrackersPublished.ids(decl))
    }

    @Test fun `the index lists every dataset and each id answers with its asset`() {
        val idx = TrackersPublished.answer(decl, "index") { asset(it) }!!
        assertEquals(4, idx.getJSONArray("datasets").length())
        for (id in TrackersPublished.ids(decl)) {
            val d = TrackersPublished.answer(decl, id) { asset(it) }
            assertNotNull("dataset $id answers", d)
            assertEquals(id, d!!.getString("id"))
            assertTrue("dataset $id carries data", d.getJSONObject("data").length() > 0)
        }
    }

    @Test fun `money is the mock data and says so`() {
        val m = TrackersPublished.answer(decl, "money") { asset(it) }!!
        assertTrue(m.getBoolean("mock"))
        val data = m.getJSONObject("data")
        assertEquals("Mock data", data.getString("label"))
        val rows: JSONArray = data.getJSONArray("rows")
        assertTrue(rows.length() > 0)
        for (i in 0 until rows.length()) for (k in listOf("date", "merchant", "category", "amount", "daily_total")) assertTrue("row $i has $k", rows.getJSONObject(i).has(k))
    }

    @Test fun `media targets Cloud Gallery and an unknown id is a 404`() {
        assertEquals("extapp:cloud-gallery", TrackersPublished.answer(decl, "media") { asset(it) }!!.getJSONObject("data").getString("target"))
        assertNull(TrackersPublished.answer(decl, "nope") { asset(it) })
    }
}
