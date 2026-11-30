// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** #1651 the keyboard's nav: five bottom tabs in order, the fleet default bars, the default Configs tail plus the app's own tab. */
class KeyboardNavChromeTest {
    // Gradle runs a module's tests from the module directory (ab_cloud-libs-shared/libs/keyboard)
    private val app = File("../../../ac_cloud-keyboard")
    private fun appFile(path: String): String { assumeTrue(File(app, path).exists()); return File(app, path).readText() }
    private val nav get() = File("src/main/java/helium314/keyboard/settings/SettingsNavHost.kt").readText()

    private fun tab(t: KbTab) = t.allPages.map { it.label }

    @Test fun theBottomTabsAreInOrder() {
        // #1754 Grabber sits right after Writer; the four tabs that existed keep their relative order
        // #1781 HandWrite sits between Keyboard and Writer
        // #1991 Home is the first icon of the bar
        assertEquals(listOf("Home", "Keyboard", "HandWrite", "Writer", "Grabber", "Mediaboards", "Textboards"), KbTab.entries.map { it.label })
        assertEquals(listOf("Keyboard", "Writer", "Mediaboards", "Textboards"), KbTab.entries.map { it.label }.filter { it != "Grabber" && it != "HandWrite" && it != "Home" })
    }

    /** #1781 the HandWrite tab: its settings (languages, auto-commit delay, stroke width, model download) and the practice pad, both host pages. */
    @Test fun handWriteTabSitsBetweenKeyboardAndWriterWithItsTwoHostPages() {
        val order = KbTab.entries.toList()
        assertEquals(KbTab.HANDWRITE, order[order.indexOf(KbTab.KEYBOARD) + 1])
        assertEquals(KbTab.WRITER, order[order.indexOf(KbTab.HANDWRITE) + 1])
        assertEquals(listOf("handwrite_settings", "handwrite_practice"), KbTab.HANDWRITE.pages.map { it.id })
        assertEquals(listOf(SettingsDestination.hostRoute("handwrite.settings"), SettingsDestination.hostRoute("handwrite.practice")), KbTab.HANDWRITE.pages.map { it.route })
        assertEquals(KbTab.HANDWRITE.route, SettingsDestination.externalRoute("handwrite"))
        assertEquals(KbTab.HANDWRITE, KbHome.HANDWRITE.tab)
        assertEquals(KbHome.entries.map { it.name }.filter { it != "CONFIGS" }, KbTab.entries.map { it.name })
        assertTrue(appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/App.kt").contains("HandWriteHost.Page("))
    }

    /** #1754 the Grabber tab: Text Selection and Screen Selection, each a host page the app draws (GrabberHost), and the Writer tab loses nothing. */
    @Test fun grabberTabHasTextAndScreenSelectionAndWriterIsUntouched() {
        assertEquals(listOf("Text Selection", "Screen Selection"), KbTab.GRABBER.pages.map { it.label })
        assertEquals(listOf("grabber_text", "grabber_screen"), KbTab.GRABBER.pages.map { it.id })
        assertEquals(listOf(SettingsDestination.hostRoute("grabber.text"), SettingsDestination.hostRoute("grabber.screen")), KbTab.GRABBER.pages.map { it.route })
        assertEquals(KbTab.GRABBER.route, SettingsDestination.externalRoute("grabber"))
        assertEquals(KbTab.GRABBER.pages[1].route, SettingsDestination.externalRoute("grabber_screen"))
        assertEquals(KbTab.GRABBER, KbTab.forRoute(SettingsDestination.hostRoute("grabber.screen")))
        assertEquals(KbTab.WRITER, KbTab.forRoute(SettingsDestination.hostRoute("enhancer")))
        assertEquals(KbTab.WRITER, KbHome.WRITER.tab)
        assertEquals(KbTab.GRABBER, KbHome.GRABBER.tab)
        // the host app draws both ids (App.kt hostPage) next to the Writer pages
        assertTrue(appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/App.kt").contains("GrabberHost.Page("))
    }

    @Test fun keyboardHasThemesDefaultDevSettingsLanguagesAndToolbarInside() {
        val k = KbTab.KEYBOARD
        assertEquals(listOf("Themes", "Settings", "Languages", "Toolbar"), k.pages.map { it.label })
        assertEquals(listOf("Default", "Dev", "Unexpected"), k.pages.first { it.label == "Themes" }.children.map { it.label })
        // Settings hosts the theme-config settings: Appearance and Advanced fold in; Secondary layouts fold under Languages
        assertTrue(tab(k).containsAll(listOf("Appearance", "Advanced")))
        assertEquals(listOf("Secondary layouts"), k.pages.first { it.label == "Languages" }.children.map { it.label })
    }

    @Test fun writerHasVoiceTranscriptionAndDictionary() {
        assertTrue(tab(KbTab.WRITER).containsAll(listOf("Voice Transcription", "Dictionary", "Enhancer", "Drafter", "Translator", "Grammar")))
    }

    /** #1652 every cloud-writer page (libs:writer-ui WriterSurface ids) is a top-nav sub-page of the Writer tab, drawn by the host page route. */
    @Test fun writerTabExposesEveryCloudWriterPageAsATopNavSubpage() {
        val routes = KbTab.WRITER.allPages.map { it.route }.toSet()
        listOf(
            "enhancer", "drafter", "translator", "grammar", // its former bottom nav (Home is removed from the keyboard's Writer: its content moved under Voice Transcription)
            "tools", "tools.enhance", "tools.translation", "tools.grammar", "tools.ai_routing", "tools.routes", // Tools
            "dictation", "settings", // Listen and its configs
        ).forEach { assertTrue(it, SettingsDestination.hostRoute(it) in routes) }
        assertFalse("Home is removed from the keyboard's Writer", SettingsDestination.hostRoute("home") in routes)
        assertTrue(nav.contains("composable(SettingsDestination.HostPage)"))
        assertTrue(nav.contains("KeyboardSettingsExtras.hostPage"))
        // the app draws them with the shared lib, not a copy
        assertTrue(appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/WriterHost.kt").contains("WriterSurface(activity"))
        assertTrue(appFile("app/build.gradle").contains("implementation project(':libs:writer-ui')"))
        assertTrue(appFile("build.json").contains("\"libs:writer-ui\""))
    }

    @Test fun mediaboardsAndTextboardsSubpages() {
        assertEquals(listOf("Emojis", "GIF", "Stickers"), KbTab.MEDIABOARDS.pages.map { it.label })
        assertEquals(listOf("Clipboard", "Keylogger"), KbTab.TEXTBOARDS.pages.map { it.label }) // #1991 Keylogger beside Clipboard // Autocomplete moved under Writer > Configs Writer
    }

    /** Rule 16: every page the old nav (#1651 five tabs, Emoji, Secondary layouts, Languages, Appearance, Advanced) reached is still reachable. */
    @Test fun everyPageReachableBeforeIsReachableAfter() {
        val before = setOf(
            SettingsDestination.Toolbar, SettingsDestination.Themes, SettingsDestination.TextEnhance, SettingsDestination.Autocomplete,
            SettingsDestination.Clipboard, SettingsDestination.Emoji, SettingsDestination.Layouts, SettingsDestination.Languages,
            SettingsDestination.Appearance, SettingsDestination.Advanced, SettingsDestination.Preferences, SettingsDestination.GestureTyping,
            SettingsDestination.Settings, SettingsDestination.DraftAnswer, SettingsDestination.Translation, SettingsDestination.GrammarCheck,
            SettingsDestination.AiRouting, SettingsDestination.VoiceTranscript, SettingsDestination.TextResume, SettingsDestination.Dictionaries,
            SettingsDestination.PersonalDictionaries,
        )
        val tabs = KbTab.entries.flatMap { it.allPages }.map { it.route }.toSet()
        // #1665 the grouped All settings (and About / Update) are reached from the Configs page's keyboard tab
        val after = tabs + keyboardConfigsRows.mapNotNull { SettingsDestination.externalRoute(it) }
        assertEquals(emptySet<String>(), before - after)
        // each declared route is an existing screen, and no page id repeats
        tabs.filterNot { it.startsWith("host/") }.forEach { r -> assertTrue(r, nav.contains("composable(SettingsDestination.${Regex("""const val (\w+) = "$r"""").find(nav)!!.groupValues[1]})")) }
        val ids = KbTab.entries.flatMap { it.allPages }.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun topAndBottomUseTheSharedDefaultNavBars() {
        val chrome = appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/KeyboardChrome.kt")
        assertTrue(chrome.contains("import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold"))
        assertTrue(chrome.contains("import com.diegonmarcos.superapp.navbarbottom.NavBarBottom"))
        assertTrue(chrome.contains("NavBarTopFirstRowScaffold("))
        assertTrue(chrome.contains("NavBarBottom("))
        // #1698 drawn from THE declaration (build.json::ui via libs:bottomnav NavDecl), not a bespoke list; sub-pages on the fleet second row
        assertTrue(chrome.contains("NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64"))
        assertTrue(chrome.contains("decl.bottomSections()"))
        assertTrue(chrome.contains("NavBarTopSecondRow("))
        assertTrue(appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/App.kt").contains("KeyboardSettingsExtras.chrome"))
        assertTrue(nav.contains("KeyboardSettingsExtras.chrome"))
    }

    @Test fun configsShowsTheDefaultTailPlusTheAppsOwnTab() {
        // Agents, Logcat, X-Ray App are linked libs that register their tab (Perms and About come with ui-nav-bars)
        val gradle = appFile("app/build.gradle")
        val json = appFile("build.json")
        listOf("agents", "logcat", "xray").forEach {
            assertTrue("gradle $it", gradle.contains("implementation project(':libs:fleetconfigs-$it')"))
            assertTrue("build.json $it", json.contains("\"libs:fleetconfigs-$it\""))
        }
        assertTrue(gradle.contains("implementation project(':libs:ui-nav-bars')"))
        // the keyboard's own tab sits before the `|` and opens the grouped All settings (#1650)
        assertTrue(appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/App.kt").contains("FleetConfigsTab(\"keyboard\""))
        assertEquals(SettingsDestination.Settings, SettingsDestination.externalRoute("all_settings"))
    }

    @Test fun theChromeClearsTheStatusBarOnceAndPagesDrawNoSecondTitleBar() {
        // #1652 edge-to-edge window: the status-bar inset is applied (and consumed) by the chrome, not drawn over
        val chrome = appFile("app/src/main/java/com/diegonmarcos/cloudkeyboard/KeyboardChrome.kt")
        assertTrue(chrome.contains("Modifier.statusBarsPadding()"))
        assertTrue(chrome.contains("consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))"))
        // one top treatment: under the chrome a page draws its actions row (search stays), not a TopAppBar
        val search = File("src/main/java/helium314/keyboard/settings/SearchScreen.kt").readText()
        assertTrue(search.contains("if (KeyboardSettingsExtras.chromeActive) Row("))
        assertTrue(search.contains("actions = actionsRow"))
        assertTrue(File("src/main/java/helium314/keyboard/settings/KeyboardSettingsExtras.kt").readText().contains("val chromeActive: Boolean get() = chrome != null"))
    }
}
