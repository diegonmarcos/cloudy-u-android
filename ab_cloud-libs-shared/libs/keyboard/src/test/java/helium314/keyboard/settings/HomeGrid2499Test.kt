// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import helium314.keyboard.latin.settings.AlwaysOnSuggestions
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2499 the keyboard's Home tab left the bottom bar and Home is the fleet's generated grid. Field parity against the rows of the
 * former Home page: each is still in Settings.
 */
class HomeGrid2499Test {
    private fun src(path: String): String =
        generateSequence(File(".").absoluteFile) { it.parentFile }.map { File(it, path) }.first { it.isFile }.readText()

    private val app = "ac_cloud-keyboard/app/src/main/java/com/diegonmarcos/cloudkeyboard"

    @Test fun everyRowOfTheFormerHomeIsInSettings() {
        // the rows the Home page drew, in its order; they are the Apps Configs > Keyboard rows
        assertEquals(listOf("suggestions_always_on", "android_settings", "update", "about", "host_extras", "all_settings"), keyboardConfigsRows)
        val chrome = src("$app/KeyboardChrome.kt")
        listOf("Make Suggestions Always on", "Android keyboard settings", "\"Update\"", "About Cloud Keyboard",
            "General and About: the tabs of this Configs page", "All settings (Keyboard / Text / Configs)",
            "AndroidKeyboardSettings.launch(ctx)", "openAt(\"update\")", "openAt(\"about\")", "openAt(\"all_settings\")",
            "putBoolean(AlwaysOnSuggestions.PREF").forEach { assertTrue(it, chrome.contains(it)) }
        assertEquals("the preference key is unchanged", "suggestions_always_on", AlwaysOnSuggestions.PREF)
        val application = src("$app/App.kt")
        assertTrue(application.contains("FleetConfigsTab(\"keyboard\", \"Keyboard\", \"settings\") { dark -> KeyboardConfigsTabBody(dark) }"))
        assertTrue("Update is also on Settings > Source", application.contains("FleetSourceExtensions.Action(\"update\", \"Update\")"))
    }

    @Test fun homeIsNoTabAndDrawsTheGeneratedGrid() {
        assertFalse(KbTab.entries.any { it.id == "home" || it.label == "Home" })
        val ui = src("ac_cloud-keyboard/build.json")
        assertFalse(ui.contains("\"id\": \"home\""))
        assertTrue(src("$app/App.kt").contains("KeyboardSettingsExtras.home = { open -> KeyboardHomeGrid(open) }"))
        assertTrue(src("$app/KeyboardChrome.kt").contains("HomeGridBody(homeSections(KeyboardChrome.decl.sections)"))
    }
}
