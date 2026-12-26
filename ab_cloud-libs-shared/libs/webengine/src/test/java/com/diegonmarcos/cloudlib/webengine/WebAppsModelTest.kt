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
            for (k in listOf("id", "state", "cached", "cached_commit", "cached_at", "wasm_bytes", "asset_bytes", "data_bytes", "total_bytes"))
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

    /** #2454 an opened app reports its bytes only when the measurement reads the profile the app ran in. */
    @Test fun `the measurement reads the profile the web app is shown in`() {
        val app = WebAppPolicy.APPS_BASE + "cloud-calc/"
        assertEquals(WebAppPolicy.profileFor(app), WebAppsRuntime.PROFILE)
        assertEquals(WebAppPolicy.profileFor(WebAppPolicy.LISTING_BASE + "cloud/webapps/?embed=1"), WebAppsRuntime.PROFILE)
        assertEquals(null, WebAppPolicy.profileFor("https://example.org/"))
        val calc = WebAppsModel.status(fixture("webapps-raw-fixture.json"), null, 5L).getJSONArray("apps")
            .let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "cloud-calc" } }
        assertEquals(1050L, calc.getLong("total_bytes"))
    }

    @Test fun `loading a web app page starts a measurement, another page does not`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val before = WebAppsRuntime.busy
        WebAppsRuntime.pageLoaded(ctx, WebAppPolicy.LISTING_BASE + "cloud/webapps/")
        assertEquals(before, WebAppsRuntime.busy)
        WebAppsRuntime.pageLoaded(ctx, WebAppPolicy.APPS_BASE + "cloud-calc/")
        assertEquals("measure *", WebAppsRuntime.busy)
    }

    @Test fun `an unreadable value reaches the Store with its reason`() {
        val raw = JSONObject("""{"apps":[{"id":"cloud-wiki","manifest":null,"caches":[],"data":0,"cache_error":"SecurityError"}]}""")
        assertEquals("SecurityError", WebAppsModel.status(raw, null, 1L).getJSONArray("apps").getJSONObject(0).getString("cache_error"))
    }
}
