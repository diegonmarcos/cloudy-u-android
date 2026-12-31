package com.diegonmarcos.superapp.boards.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2106 style guard of Notify > Boards > Weather > Charts and the shared time chart it draws with (libs:ops OpsTimeChart): theme
 * tokens only. No colour literal (Color(0x..), Color(r, g, b), Color.Red / White / Black ..., android.graphics.Color, a hex string) and
 * no monospace in the chart sources; every colour comes from LocalKitPalette (the only Color members allowed are Transparent and
 * Unspecified). The charts also draw on the palette's own surface (a plate), so the tokens read in a light and a dark theme. Proven red on
 * planted lines and on a planted copy of each file.
 */
class WeatherChartsStyleGuardTest {
    private val app = System.getProperty("user.dir")!!
    private val files by lazy {
        listOf("src/main/java/com/diegonmarcos/superapp/boards/weather/WeatherChartsView.kt",
            "src/main/java/com/diegonmarcos/superapp/boards/weather/WeatherCharts.kt",
            "src/main/java/com/diegonmarcos/superapp/boards/weather/WeatherSea.kt",
            "../../ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/OpsTimeChart.kt").map { File(app, it) }
    }

    private val rules = listOf(
        Regex("""FontFamily\.Monospace""") to "monospace family",
        Regex("""\bmonospace\b""", RegexOption.IGNORE_CASE) to "monospace",
        Regex("""Color\(\s*0x""") to "colour literal Color(0x..)",
        Regex("""Color\(\s*\d+(\.\d+f?)?\s*,""") to "colour literal Color(r, g, b)",
        Regex("""Color\.(Red|Green|Blue|Black|White|Gray|Grey|DarkGray|LightGray|Yellow|Cyan|Magenta)\b""") to "named colour",
        Regex("""android\.graphics\.Color\b""") to "android.graphics.Color",
        Regex("""#[0-9A-Fa-f]{6,8}\b""") to "hex colour",
        Regex("""NotifCard\.(surface|title|body|meta|pill)\b""") to "fixed Notify ink instead of a palette token",
    )

    /** The offending lines of [text] (comment lines are text, not code: skipped). */
    fun offences(name: String, text: String): List<String> = text.lines().withIndex()
        .filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && !l.trimStart().startsWith("/**") }
        .flatMap { (i, l) -> rules.filter { it.first.containsMatchIn(l) }.map { "$name:${i + 1} ${it.second}: ${l.trim().take(100)}" } }

    @Test fun `the charts and the shared time chart use theme tokens only`() {
        files.forEach { assertTrue("${it.path} is missing", it.isFile) }
        assertEquals(emptyList<String>(), files.flatMap { offences(it.name, it.readText()) })
        // the colours the charts paint with are palette roles
        val view = files[0].readText()
        assertTrue(view.contains("LocalKitPalette.current"))
        for (role in listOf("p.bad", "p.accent", "p.warn", "p.ok", "p.textPrimary", "p.surface")) assertTrue("$role unused", view.contains(role))
        val kit = files[3].readText()
        for (role in listOf("p.surface", "p.hairline", "p.textSecondary", "p.textPrimary")) assertTrue("kit $role unused", kit.contains(role))
    }

    @Test fun `the guard goes red on each planted line and on a planted copy`() {
        listOf(
            "val s = TextStyle(fontFamily = FontFamily.Monospace)",
            "OpsTimeLine(\"t\", v, Color(0xFFB22222))",
            "OpsTimeLine(\"t\", v, Color(178, 34, 34))",
            "drawRect(Color.White, o, s)",
            "val c = android.graphics.Color.RED",
            "val hex = \"#7B3FBF\"",
            "Text(x, color = NotifCard.title)",
        ).forEach { assertTrue("'$it' stays green", offences("planted", it).isNotEmpty()) }
        assertTrue(offences("ok", "Box(Modifier.background(Color.Transparent).background(p.accent))").isEmpty())
        for (f in files) {
            val planted = f.readText() + "\nprivate val PURPLE = Color(0xFF7B3FBF)\n"
            assertTrue("${f.name} planted copy stays green", offences(f.name, planted).isNotEmpty())
        }
    }
}
