package com.diegonmarcos.cloudc3

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2105 style guard of the Analytics console and the shared chart kit it draws with: theme tokens only. No monospace family and no
 * colour literal (Color(0x..), Color(r, g, b), Color.Red / Black / White / Gray ... or android.graphics.Color) in the page's sources or in
 * libs:ops charts; the only Color members allowed are Transparent and Unspecified. Proven red on planted lines.
 */
class AnalyticsStyleGuardTest {
    private fun module() = FleetFixtures.moduleDir()
    private val files by lazy {
        listOf("app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsScreens.kt", "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsConsole.kt",
            // the page is shared with the browser: its phone host and both platform halves hold to the same rules
            "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsFragment.kt", "app/src/main/java/com/diegonmarcos/cloudc3/pages/AnalyticsPlatform.kt",
            "app/src/wasmJsMain/kotlin/com/diegonmarcos/cloudc3/pages/AnalyticsPlatform.kt",
            "../ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/OpsCharts.kt",
            "../ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/OpsTable.kt").map { File(module(), it).src() }
    }

    private val rules = listOf(
        Regex("""FontFamily\.Monospace""") to "monospace family",
        Regex("""\bmonospace\b""", RegexOption.IGNORE_CASE) to "monospace",
        Regex("""Color\(\s*0x""") to "colour literal Color(0x..)",
        Regex("""Color\(\s*\d+(\.\d+f?)?\s*,""") to "colour literal Color(r, g, b)",
        Regex("""Color\.(Red|Green|Blue|Black|White|Gray|Grey|DarkGray|LightGray|Yellow|Cyan|Magenta)\b""") to "named colour",
        Regex("""android\.graphics\.Color\b""") to "android.graphics.Color",
        Regex("""#[0-9A-Fa-f]{6,8}\b""") to "hex colour",
    )

    /** The offending lines of [text] (comment lines are text, not code: skipped). */
    fun offences(name: String, text: String): List<String> = text.lines().withIndex()
        .filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && !l.trimStart().startsWith("/**") }
        .flatMap { (i, l) -> rules.filter { it.first.containsMatchIn(l) }.map { "$name:${i + 1} ${it.second}: ${l.trim().take(100)}" } }

    @Test fun `the console and the chart kit use theme tokens only`() {
        files.forEach { assertTrue("${it.path} is missing", it.isFile) }
        assertEquals(emptyList<String>(), files.flatMap { offences(it.name, it.readText()) })
    }

    @Test fun `the guard goes red on each planted line`() {
        listOf(
            "val s = TextStyle(fontFamily = FontFamily.Monospace)",
            "Text(\"x\", color = Color(0xFF112233))",
            "Text(\"x\", color = Color(12, 34, 56))",
            "Box(Modifier.background(Color.White))",
            "val c = android.graphics.Color.RED",
            "val hex = \"#A0B0C0\"",
        ).forEach { assertTrue("'$it' stays green", offences("planted", it).isNotEmpty()) }
        assertTrue(offences("ok", "Box(Modifier.background(Color.Transparent).background(p.accent))").isEmpty())
    }
}
