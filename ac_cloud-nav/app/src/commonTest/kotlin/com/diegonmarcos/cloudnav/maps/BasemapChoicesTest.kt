package com.diegonmarcos.cloudnav.maps

import kotlin.test.Test
import kotlin.test.assertEquals

class BasemapChoicesTest {
    private val json = """{"order":["light","vector_dark","satellite_hybrid","gone"],
        "light":{"label":"Standard","tiles":"t"},
        "vector_dark":{"label":"Dark (Vector)","vector_style_url":"u"},
        "satellite_hybrid":{"label":"Satellite (labels)","hybrid":true},
        "nature":{"label":"not listed"}}"""

    @Test fun declaredOrderLabelsAndKinds() {
        assertEquals(
            listOf(
                BasemapChoice("light", "Standard", "Raster — fixed tile images"),
                BasemapChoice("vector_dark", "Dark (Vector)", "Vector — English labels, on-device"),
                BasemapChoice("satellite_hybrid", "Satellite (labels)", "Hybrid — imagery + English vector overlay"),
            ),
            BasemapChoices.parse(json),
        )
    }

    @Test fun anUnreadableDeclarationListsNothing() {
        assertEquals(emptyList(), BasemapChoices.parse("not json"))
    }
}
