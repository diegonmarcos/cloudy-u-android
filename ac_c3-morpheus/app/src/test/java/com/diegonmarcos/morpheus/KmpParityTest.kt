package com.diegonmarcos.morpheus

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2463 field parity of the Kotlin Multiplatform port: the tabs, the declared addresses and every field of the probe registry page. */
class KmpParityTest {
    @Test fun theTabsAreTheDeclaredPages() {
        val pages = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("sections")
        assertEquals((0 until pages.length()).map { pages.getJSONObject(it).getString("id") }, Tab.entries.map { it.name.lowercase() })
        assertEquals(listOf("Workflows", "Health", "Fleet", "Boards"), Tab.entries.map { it.label })
    }

    @Test fun theAddressesAreTheDeclaredOnes() {
        val d = JSONObject(File("../build.json").readText()).getJSONObject("surfaces")
        val s = platformSurfaces()
        assertEquals(
            listOf("dagu_url", "paca_url", "paca_direct", "superapp_package").map { d.getString(it) },
            listOf(s.daguUrl, s.pacaUrl, s.pacaDirect, s.superappPackage),
        )
        assertTrue(s.authHost.isNotBlank())
    }

    @Test fun everyFieldOfTheProbeRegistryIsDrawn() {
        val html = registryHtml(
            """{"endpoint_probes":[{"name":"n<1","reach":"mesh","url":"u&1","description":"d1","topic":"t1"}],
                "script_probes":[{"name":"s1","description":"d2","dag":"g1","topic":"t2","known_defect":"k1"},{"name":"s2"}]}""",
        )
        val rows = "<div class=r><b>n&lt;1</b> <span class=t>mesh</span><br><code>u&amp;1</code><br>" +
            "<span class=n>d1</span><br><span class=n>ntfy: t1</span></div>"
        assertTrue(html, rows in html)
        assertTrue(html, "<div class=r><b>s1</b><br><span class=n>d2</span><br><span class=n>dag: g1 &middot; ntfy: t2</span>" +
            "<div class=d>KNOWN DEFECT — k1</div></div>" in html)
        assertTrue(html, "<div class=r><b>s2</b><br><span class=n></span><br><span class=n>dag:  &middot; ntfy: </span></div>" in html)
        for (heading in listOf("DECLARATIONS ONLY", "<h2>Endpoint probes</h2>", "<h2>Script probes</h2>", "<h2>Not wired</h2>")) assertTrue(heading, heading in html)
        assertTrue(html.endsWith("</body></html>"))
        assertThrows(IllegalArgumentException::class.java) { registryHtml("not json {") }
        assertThrows(IllegalArgumentException::class.java) { registryHtml("""{"endpoint_probes":[1]}""") }
    }
}
