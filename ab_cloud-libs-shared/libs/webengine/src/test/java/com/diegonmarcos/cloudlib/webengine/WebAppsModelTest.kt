package com.diegonmarcos.cloudlib.webengine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2359 the measurement of a fixture: cache names, sizes and outdated detection. The expected status is also Cloud Store's IPC fixture. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppsModelTest {
    private fun fixture(name: String) = JSONObject(javaClass.classLoader!!.getResource(name)!!.readText())

    @Test fun `the raw measurement becomes the status the Store reads`() {
        val want = fixture("webapps-ipc-fixture.json")
        val got = WebAppsModel.status(fixture("webapps-raw-fixture.json"), null, 1700000000001L)
        assertEquals(want.getLong("usage_bytes"), got.getLong("usage_bytes"))
        val a = want.getJSONArray("apps")
        val b = got.getJSONArray("apps")
        assertEquals(a.length(), b.length())
        for (i in 0 until a.length()) {
            val w = a.getJSONObject(i)
            val g = b.getJSONObject(i)
            for (k in w.keys()) assertEquals("${w.getString("id")} $k", w.get(k).toString().length, g.get(k).toString().length)
            for (k in listOf("id", "state", "cached", "cached_commit", "updated_at", "wasm_bytes", "asset_bytes", "data_bytes", "total_bytes"))
                assertEquals("${w.getString("id")} $k", w.get(k).toString(), g.get(k).toString())
        }
    }

    @Test fun `the state follows the real cache, never the manifest alone`() {
        assertEquals(WebAppsModel.NOT_CACHED, WebAppsModel.state("abc", null))
        assertEquals(WebAppsModel.OUTDATED, WebAppsModel.state("abc", "abd"))
        assertEquals(WebAppsModel.CURRENT, WebAppsModel.state("abc", "abc"))
        assertEquals(WebAppsModel.NOT_PUBLISHED, WebAppsModel.state(null, "abc"))
    }

    @Test fun `offline keeps the last published side`() {
        val before = fixture("webapps-ipc-fixture.json")
        val raw = JSONObject("""{"apps":[{"id":"cloud-wiki","manifest":null,"offline":true,"caches":[],"data":0}]}""")
        val app = WebAppsModel.status(raw, before, 1L).getJSONArray("apps").getJSONObject(0)
        assertEquals("ccc", app.getJSONObject("published").getString("commit"))
        assertEquals(WebAppsModel.NOT_CACHED, app.getString("state"))
    }
}
