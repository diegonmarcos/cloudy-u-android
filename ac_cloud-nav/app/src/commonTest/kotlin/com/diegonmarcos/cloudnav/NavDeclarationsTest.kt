package com.diegonmarcos.cloudnav

import kotlin.test.Test
import kotlin.test.assertEquals

/** Every field of the shell declarations, and the default the APK's parser gave each optional one. */
class NavDeclarationsTest {
    @Test fun everyFieldAndDefault() {
        assertEquals(
            listOf(SearchIsland("a", "A", "star", "")),
            NavDeclarations.islands("""[{"id":"a","label":"A"}]"""),
        )
        assertEquals(
            listOf(PlaceCategory("b", "Bars", "place", "amenity=bar", "E")),
            NavDeclarations.placeCategories("""[{"id":"b","label":"Bars","query":"amenity=bar","emoji":"E"}]"""),
        )
        assertEquals(
            listOf(PoiField("phone", listOf("contact:phone"), "phone", "", "phone"), PoiField("x", emptyList(), "X", "e", "text")),
            NavDeclarations.poiDetailFields(
                """[{"tag":"phone","alt":["contact:phone"],"kind":"phone"},{"tag":"x","label":"X","emoji":"e"}]""",
            ),
        )
        assertEquals(
            listOf(SearchScope("city", "city", "", 25.0), SearchScope("world", "World", "W", 0.0)),
            NavDeclarations.searchScopes("""[{"id":"city","radius_km":25},{"id":"world","label":"World","emoji":"W"}]"""),
        )
        val modes = NavDeclarations.cockpitModes(
            """[{"id":"car"},{"id":"air","label":"Plane","emoji":"P","accent":"#FFB020","style":"satellite","zoom":12,
               "tilt":45.0,"follow_bearing":false,"speed_unit":"kn","alt_unit":"ft","gauges":["speed","horizon"]}]""",
        )
        assertEquals(
            CockpitMode("car", "car", "", 0xFF4DA3FF.toInt(), "dark", 17.0, 0.0, true, "kmh", "m", emptyList()),
            modes[0],
        )
        assertEquals(
            CockpitMode("air", "Plane", "P", 0xFFFFB020.toInt(), "satellite", 12.0, 45.0, false, "kn", "ft", listOf("speed", "horizon")),
            modes[1],
        )
        assertEquals(0x80010203.toInt(), NavDeclarations.color("#80010203", 0))
        assertEquals(7, NavDeclarations.color("red", 7))
    }
}
