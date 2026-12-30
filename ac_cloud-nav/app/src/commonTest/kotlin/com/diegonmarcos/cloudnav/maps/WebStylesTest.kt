package com.diegonmarcos.cloudnav.maps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebStylesTest {
    private val json = """{"default_family":"vector","order":["light","satellite","vector_light","satellite_hybrid"],
        "light":{"tiles":"https://t/{z}/{x}/{y}.png","attribution":"A","maxzoom":19,"vector_equivalent":"vector_light"},
        "satellite":{"tiles":"https://s/{z}/{y}/{x}","vector_equivalent":"satellite_hybrid"},
        "vector_light":{"vector_style_url":"https://v/positron"},
        "satellite_hybrid":{"hybrid":true,"base_style":"satellite","vector_overlay_url":"https://v/bright"}}"""
    private val styles = WebStyles(json)

    @Test fun aPinWinsThenTheFamily() {
        assertEquals("satellite", styles.resolve("light", "satellite", true))
        assertEquals("vector_light", styles.resolve("light", null, true))
        assertEquals("light", styles.resolve("light", "gone", false))
        assertEquals("light", styles.next("satellite_hybrid"))
    }

    @Test fun aDeclaredDefaultCoversEveryScreen() {
        val pinned = WebStyles(json.replaceFirst("{", """{"default_style":"vector_light","""))
        assertEquals("vector_light", pinned.resolve("satellite", null, false))
    }

    @Test fun vectorRasterAndHybrid() {
        assertEquals(false, styles.style("vector_light").inline)
        assertEquals("https://v/positron", styles.style("vector_light").style)
        assertTrue("https://t/{z}/{x}/{y}.png" in styles.style("light").style)
        val hybrid = styles.style("satellite_hybrid")
        assertTrue("https://s/{z}/{y}/{x}" in hybrid.style)
        assertEquals("https://v/bright", hybrid.overlayUrl)
    }
}
