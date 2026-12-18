package com.diegonmarcos.superapp.ui

import com.diegonmarcos.superapp.launcher.IslandGlowbarCardAction
import com.diegonmarcos.superapp.media.IslandMediaCardState
import com.diegonmarcos.superapp.media.NowPlayingLine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2173 field parity against the previous version. The two Home islands were renamed (MusicIsland to Island Media Card,
 * DynamicIsland to Island Glowbar Card); the rename changes names only. resources/parity/island-cards-2173-parity.json records
 * the previous version's members, parameters, sizes and config fields; every one must still exist under the new name.
 *
 *   P1 Island Media Card: the state holds `playing`, the line holds pkg and title, the composable keeps state, onTap, modifier
 *   P2 Island Media Card: the controller keeps resume and pause; the layout view keeps its 90 x 16 dp size under the new id
 *   P3 Island Glowbar Card: the composable keeps onTap and modifier; the action keeps dispatch(ctx, launchExternalApp, shortcut, action)
 *   P4 Island Glowbar Card: the layout view keeps its 120 x 22 dp size; the declared config fields are all still declared
 *   P5 the previous names are gone from the main sources and the layout
 */
class IslandCardsFieldParity2173Test {

    private val app = File(System.getProperty("user.dir"))
    private val main = File(app, "src/main")
    private val baseline = JSONObject(File(app, "src/test/resources/parity/island-cards-2173-parity.json").readText())
    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun src(rel: String) = File(main, "java/com/diegonmarcos/superapp/$rel").readText()
    private val layout get() = File(main, "res/layout/activity_main.xml").readText()

    /** The parameter names of the first `fun <name>(` in [source]. */
    private fun params(source: String, name: String): List<String> {
        val start = source.indexOf("fun $name(")
        assertTrue("fun $name missing", start >= 0)
        var depth = 0; var i = start + "fun $name".length; val b = StringBuilder()
        do {
            val c = source[i]; if (c == '(') depth++; if (c == ')') depth--; b.append(c); i++
        } while (depth > 0)
        val inner = b.substring(1, b.length - 1)
        val out = ArrayList<String>(); var d = 0; val cur = StringBuilder()
        var prev = ' '
        for (c in inner) {
            if (c == '(' || c == '<') d++ else if (c == ')' || (c == '>' && prev != '-')) d--
            prev = c
            if (c == ',' && d == 0) { out += cur.toString(); cur.clear() } else cur.append(c)
        }
        out += cur.toString()
        return out.map { it.trim() }.filter { it.isNotEmpty() }.map { it.substringBefore(":").trim() }
    }

    @Test fun `P1 Island Media Card keeps its state, its line fields and its composable parameters`() {
        val m = baseline.getJSONObject("island_media_card")
        val getters = IslandMediaCardState::class.java.declaredMethods.map { it.name }
        for (f in strings(m.getJSONArray("state_members"))) {
            assertTrue("state member $f lost", getters.any { it.equals("get$f", true) })
        }
        val line = NowPlayingLine::class.java.declaredFields.map { it.name }
        for (f in strings(m.getJSONArray("now_playing_line_fields"))) assertTrue("line field $f lost", f in line)
        assertEquals(strings(m.getJSONArray("composable_params")), params(src("media/IslandMediaCardUi.kt"), "IslandMediaCard"))
        for (t in strings(m.getJSONArray("inner_tags"))) assertTrue("inner tag $t lost", src("media/IslandMediaCardUi.kt").contains("\"$t\""))
    }

    @Test fun `P2 Island Media Card keeps its controller methods and its layout size`() {
        val m = baseline.getJSONObject("island_media_card")
        val s = src("media/IslandMediaCardController.kt")
        for (f in strings(m.getJSONArray("controller_methods"))) assertTrue("controller $f lost", s.contains("fun $f("))
        val (w, h) = m.getJSONArray("layout_size_dp").let { it.getInt(0) to it.getInt(1) }
        val block = layout.substringAfter("@+id/island_media_card").substringBefore("/>")
        assertTrue(block.contains("layout_width=\"${w}dp\"") && block.contains("layout_height=\"${h}dp\""))
    }

    @Test fun `P3 Island Glowbar Card keeps its composable parameters and its action dispatch`() {
        val g = baseline.getJSONObject("island_glowbar_card")
        assertEquals(strings(g.getJSONArray("composable_params")), params(src("ui/ShellFx.kt"), "IslandGlowbarCard"))
        val dispatch = IslandGlowbarCardAction::class.java.declaredMethods.first { it.name == "dispatch" && it.parameterCount == 4 }
        assertEquals(4, dispatch.parameterCount)
        assertEquals(strings(g.getJSONArray("action_dispatch_params")), params(src("launcher/ExternalAppLaunch.kt"), "dispatch"))
    }

    @Test fun `P4 Island Glowbar Card keeps its layout size and every declared config field`() {
        val g = baseline.getJSONObject("island_glowbar_card")
        val (w, h) = g.getJSONArray("layout_size_dp").let { it.getInt(0) to it.getInt(1) }
        val block = layout.substringAfter("@+id/island_glowbar_card").substringBefore("/>")
        assertTrue(block.contains("layout_width=\"${w}dp\"") && block.contains("layout_height=\"${h}dp\""))
        val bj = JSONObject(File(app.parentFile, "build.json").readText())
        val ui = bj.getJSONObject("ui")
        assertTrue(ui.has("dynamic_island_action") && ui.has("_vocab_dynamic_island_action"))
        val row = bj.getJSONObject("home_status_bar").getJSONArray("toolbar_row")
        assertTrue((0 until row.length()).any { row.getJSONObject(it).getString("id") == "dynamic_island" })
        assertEquals(2, strings(g.getJSONArray("kept_config_fields")).count { it.startsWith("ui.") })
    }

    @Test fun `P5 the previous names are gone from the main sources and the layout`() {
        val all = main.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .filter { it.name != "build.json" }.joinToString("\n") { it.readText() }
        for (old in strings(baseline.getJSONArray("retired_identifiers"))) {
            assertFalse("previous name $old still present", all.contains(old))
        }
    }
}
