package com.diegonmarcos.superapp.boards.mobility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2107 style guard of the Mobility transit cards: theme tokens only. No colour literal (Color(0x..), Color(r, g, b), Color.Red / White /
 * Black ..., android.graphics.Color, a hex string) and no monospace in the card sources; every colour comes from LocalKitPalette (the
 * status words paint with ok / warn / bad / accent / textSecondary). Proven red on planted lines and on a planted copy of each file.
 */
class TransitStyleGuardTest {
    private val app = System.getProperty("user.dir")!!
    private val files by lazy {
        listOf("TransitCard.kt", "Transit.kt", "TransitStore.kt").map { File(app, "src/main/java/com/diegonmarcos/superapp/boards/mobility/$it") }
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

    fun offences(name: String, text: String): List<String> = text.lines().withIndex()
        .filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && !l.trimStart().startsWith("/**") }
        .flatMap { (i, l) -> rules.filter { it.first.containsMatchIn(l) }.map { "$name:${i + 1} ${it.second}: ${l.trim().take(100)}" } }

    @Test fun `the transit cards use theme tokens only`() {
        files.forEach { assertTrue("${it.path} is missing", it.isFile) }
        assertEquals(emptyList<String>(), files.flatMap { offences(it.name, it.readText()) })
        val card = files[0].readText()
        assertTrue(card.contains("LocalKitPalette.current"))
        for (role in listOf("p.ok", "p.warn", "p.bad", "p.accent", "p.textPrimary", "p.textSecondary", "p.hairline")) assertTrue("$role unused", card.contains(role))
    }

    @Test fun `the guard goes red on each planted line and on a planted copy`() {
        listOf(
            "val s = TextStyle(fontFamily = FontFamily.Monospace)",
            "Text(d.line, color = Color(0xFFB22222))",
            "Text(d.line, color = Color(178, 34, 34))",
            "Text(d.line, color = Color.Red)",
            "val c = android.graphics.Color.RED",
            "val hex = \"#7B3FBF\"",
            "Text(x, color = NotifCard.title)",
        ).forEach { assertTrue("'$it' stays green", offences("planted", it).isNotEmpty()) }
        assertTrue(offences("ok", "Text(x, color = p.warn)").isEmpty())
        for (f in files) {
            val planted = f.readText() + "\nprivate val LATE = Color(0xFFE2B85C)\n"
            assertTrue("${f.name} planted copy stays green", offences(f.name, planted).isNotEmpty())
        }
    }
}
