package com.diegonmarcos.cgomniverse

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2510 a world or a listing never leaves the app: no ACTION_VIEW, Custom Tabs or browser hand-off in any source. */
class NoExternalBrowserTest {
    private val handOff = Regex("ACTION_VIEW|CustomTabs|openInBrowser|openInCloudBrowser|rememberBrowser|openUrl\\(|LocalUriHandler|openUri\\(")

    /** SectionPage's declared `entry` rows are links by declaration (none is a world or a listing): that one call is the exception. */
    private val allowed = "SectionPage.kt" to "actions.openUrl(url)"

    private fun sources(): Map<String, String> = File("src").listFiles()!!.filter { it.isDirectory && !it.name.startsWith("test") }
        .flatMap { d -> d.walk().filter { it.extension == "kt" }.toList() }.associate { it.path to it.readText() }

    private fun offences(sources: Map<String, String>): List<String> = sources.flatMap { (path, text) ->
        val code = if (path.endsWith(allowed.first)) text.replaceFirst(allowed.second, "") else text
        handOff.findAll(code).map { "$path: ${it.value}" }.toList()
    }

    @Test fun nothingOpensAnExternalBrowser() {
        val all = sources()
        assertTrue("no sources were read", all.keys.any { it.endsWith("GalaxyPage.kt") } && all.keys.any { it.endsWith("SeamsWasm.kt") })
        assertEquals(emptyList<String>(), offences(all))
    }

    /** The Wayback copy, once a browser hand-off, still opens: in the view the world is in, on the phone and on the web. */
    @Test fun theWaybackCopyOpensInTheSameView() {
        val all = sources()
        fun source(name: String) = all.getValue(all.keys.first { it.endsWith(name) })
        assertTrue("the offline card lost Wayback", source("GalaxyPage.kt").contains("web?.loadUrl(w.wayback)"))
        assertTrue("the web frame lost Wayback", source("SeamsWasm.kt").contains("Frame(if (wayback) w.wayback else"))
    }

    /** The mutants: each planted hand-off turns the guard red. */
    @Test fun aPlantedHandOffIsCaught() {
        val all = sources()
        val path = all.keys.first { it.endsWith("GalaxyPage.kt") }
        listOf(
            "startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(w.url)))", "CustomTabsIntent.Builder().build()",
            "CloudWeb.openInCloudBrowser(ctx, w.url)", "actions.openUrl(w.url)",
        ).forEach { mutant -> assertEquals(mutant, 1, offences(all + (path to all.getValue(path) + "\n" + mutant)).size) }
    }
}
