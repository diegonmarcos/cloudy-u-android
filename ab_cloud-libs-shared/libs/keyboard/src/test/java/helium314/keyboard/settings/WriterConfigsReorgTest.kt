package helium314.keyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1993 the Writer config reorg and #1992 the Suggestions subpage, pinned:
 *  - no distinct Writer config was lost (only the duplicate Tools INDEX went; its five pages moved under Configs Writer, each once);
 *  - "Configs Writer" lands on the Writer's own configs menu, never the main keyboard Config menu (the host app's General page);
 *  - Theme left Writer for the main keyboard config; Model and OCR sit inside AI routing (with Routes);
 *  - Suggestions holds every setting Text correction defines, plus the learning tools; the originals stay.
 * Mutations: ac_cloud-keyboard/ci/suggestions-mutants.txt.
 */
class WriterConfigsReorgTest {
    private fun root() = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ac_cloud-keyboard/build.json").isFile }
    private val kb get() = File(root(), "ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard")
    private fun surface() = File(root(), "ab_cloud-libs-shared/libs/writer-ui/src/main/java/com/diegonmarcos/cloudwriter/WriterSurface.kt").readText()
    private val writerAll get() = KbTab.WRITER.allPages
    private val configs get() = KbTab.WRITER.pages.last()
    private fun parentOf(id: String): String? = configs.flatten().firstOrNull { p -> p.children.any { it.id == id } }?.id

    // ── (1) the duplicate Tools pages merged into Configs Writer, nothing distinct lost ──────────────

    /** Every distinct Writer config page the nav had before #1993 (id -> route). */
    private val beforeConfigs = mapOf(
        "writer_tools_enhance" to "tools.enhance", "writer_tools_translation" to "tools.translation", "writer_tools_grammar" to "tools.grammar",
        "writer_tools_ai_routing" to "tools.ai_routing", "writer_tools_routes" to "tools.routes",
    ).mapValues { SettingsDestination.hostRoute(it.value) } + mapOf(
        "kb_writing_tools" to SettingsDestination.TextEnhance, "kb_drafter" to SettingsDestination.DraftAnswer, "kb_summarise" to SettingsDestination.TextResume,
        "kb_translator" to SettingsDestination.Translation, "kb_grammar" to SettingsDestination.GrammarCheck, "autocomplete" to SettingsDestination.Autocomplete,
        "text_correction" to SettingsDestination.TextCorrection, "voice_transcription_settings" to SettingsDestination.VoiceTranscript,
        "dictionary" to SettingsDestination.Dictionaries, "personal_dictionary" to SettingsDestination.PersonalDictionaries, "kb_ai_routing" to SettingsDestination.AiRouting,
    )

    @Test fun everyDistinctWriterConfigSurvivesExactlyOnce() {
        val after = writerAll.groupBy { it.id }
        beforeConfigs.forEach { (id, route) ->
            assertEquals("config $id appears exactly once", 1, after[id]?.size)
            assertEquals("config $id keeps its route", route, after.getValue(id).single().route)
            assertTrue("config $id lives under Configs Writer", configs.flatten().any { it.id == id })
        }
        assertEquals("no route is shown twice in Writer", writerAll.size, writerAll.map { it.route }.toSet().size)
    }

    @Test fun theToolsIndexAndItsTopLevelCopyAreGone() {
        assertFalse("writer_tools" in writerAll.map { it.id })
        assertFalse(SettingsDestination.hostRoute("tools") in writerAll.map { it.route })
        assertEquals(listOf("writer_enhancer", "writer_drafter", "writer_translator", "writer_grammar", "voice_transcription", "writer_configs"),
            KbTab.WRITER.pages.map { it.id })
        assertEquals("Writer text enhancement sits under Text enhancement", "kb_writing_tools", parentOf("writer_tools_enhance"))
        assertEquals("kb_translator", parentOf("writer_tools_translation"))
        assertEquals("kb_grammar", parentOf("writer_tools_grammar"))
    }

    // ── (2) Configs Writer lands on the Writer configs, not the main keyboard Config menu ───────────

    @Test fun configsWriterLandsOnTheWritersOwnMenu() {
        assertEquals(SettingsDestination.hostRoute("settings"), configs.route)
        val s = surface()
        assertTrue("an embedded surface draws the Writer configs menu", s.contains("PAGE_CONFIGS -> if (embedded) WriterConfigsIndex() else ConfigsScreen()"))
        val index = s.substring(s.indexOf("private fun WriterConfigsIndex()"), s.indexOf("private fun WriterConfigsIndex()") + 900)
        assertFalse("the menu never draws the host's General / Perms / About", index.contains("FleetConfigsPageBody") || index.contains("KeyboardConfigsTabBody") || index.contains("withTail"))
        assertTrue(File(root(), "ac_cloud-keyboard/app/src/main/java/com/diegonmarcos/cloudkeyboard/WriterHost.kt").readText().contains("embedded = true"))
        // every topic of the menu is a child of Configs Writer
        val topics = Regex("\"([^\"]+)\" to \"[^\"]+\",").findAll(s.substring(s.indexOf("val WRITER_CONFIG_TOPICS"), s.indexOf("val WRITER_CONFIG_TOPICS") + 1500)).map { it.groupValues[1] }.toList()
        assertEquals(configs.children.map { it.label }, topics)
    }

    // ── (3) Theme out of Writer, into the main keyboard config ───────────────────────────────────

    @Test fun themeLivesInTheMainKeyboardConfigNotInWriter() {
        val appearance = SettingsDestination.hostRoute("configs.appearance")
        assertFalse("Theme is not in Writer", appearance in writerAll.map { it.route })
        assertEquals(listOf(appearance), KbTab.KEYBOARD.allPages.filter { it.route == appearance }.map { it.route })
        assertEquals("writer_theme", KbTab.KEYBOARD.allPages.first { it.route == appearance }.id)
        assertTrue("it sits under Keyboard > Settings", KbTab.KEYBOARD.pages.first { it.id == "settings" }.children.any { it.id == "writer_theme" })
        assertTrue(surface().contains("PAGE_CFG_APPEARANCE, PAGE_CFG_MODELS, PAGE_CFG_OCR -> ConfigsOwnPage("))
    }

    // ── (4)(5) Model and OCR inside AI routing ───────────────────────────────────────────────────

    @Test fun modelOcrAndRoutesAreInsideAiRouting() {
        assertEquals("kb_ai_routing", parentOf("writer_models"))
        assertEquals("kb_ai_routing", parentOf("writer_ocr"))
        assertEquals("kb_ai_routing", parentOf("writer_tools_routes"))
        assertEquals("kb_ai_routing", parentOf("writer_tools_ai_routing"))
        assertEquals(SettingsDestination.hostRoute("configs.models"), writerAll.first { it.id == "writer_models" }.route)
        assertEquals(SettingsDestination.hostRoute("configs.ocr"), writerAll.first { it.id == "writer_ocr" }.route)
        // no top-level Model / OCR page is left in Writer or Configs Writer's own list
        assertFalse(configs.children.any { it.id == "writer_models" || it.id == "writer_ocr" })
        val s = surface()
        assertTrue(s.contains("\"models\" -> { StatusCard(); ModelSection(); NoteText(stringResource(R.string.token_note)) }"))
        assertTrue(s.contains("\"ocr\" -> OcrSection()"))
    }

    // ── #1992 the Suggestions subpage ────────────────────────────────────────────────────────────

    private fun keysIn(src: String): Set<String> =
        Regex("""(Settings\.PREF_\w+|SettingsWithoutKey\.\w+|AlwaysOnSuggestions\.PREF)""").findAll(src).map { it.value }.toSet()

    @Test fun suggestionsIsAWriterSubpageWithItsLearningTools() {
        val sug = configs.children.first { it.id == "writer_suggestions" }
        assertEquals("Suggestions", sug.label)
        assertEquals(SettingsDestination.Suggestions, sug.route)
        assertEquals(listOf(SettingsDestination.SuggestionLearning), sug.children.map { it.route })
        val nav = File(kb, "settings/SettingsNavHost.kt").readText()
        assertTrue(nav.contains("composable(SettingsDestination.Suggestions)") && nav.contains("composable(SettingsDestination.SuggestionLearning)"))
    }

    @Test fun suggestionsHoldsEverySettingTextCorrectionDefines() {
        val tc = File(kb, "settings/screens/TextCorrectionScreen.kt").readText()
        val defined = Regex("""Setting\(\s*context,\s*(Settings\.PREF_\w+|SettingsWithoutKey\.\w+|AlwaysOnSuggestions\.PREF)""").findAll(tc).map { it.groupValues[1] }.toSet()
        val listed = keysIn(tc.substring(tc.indexOf("val items = listOf("), tc.indexOf("SearchSettingsScreen(", tc.indexOf("val items = listOf("))))
        val decl = keysIn(File(kb, "settings/SuggestionSettingsDecl.kt").readText().substringBefore("val LEARNING_KEYS"))
        assertTrue(defined.size >= 25)
        assertEquals("missing from Suggestions: " + (defined - decl), emptySet<String>(), defined - decl)
        assertEquals("missing from Suggestions: " + (listed - decl), emptySet<String>(), listed - decl)
        // the requested ones by name: always-on, show-suggestions, auto-correct, auto-capitalise, next-word, personalised learning, block-offensive
        listOf("AlwaysOnSuggestions.PREF", "Settings.PREF_SHOW_SUGGESTIONS", "Settings.PREF_MORE_AUTO_CORRECTION", "Settings.PREF_AUTO_CAP", "Settings.PREF_BIGRAM_PREDICTIONS",
            "Settings.PREF_KEY_USE_PERSONALIZED_DICTS", "Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE").forEach { assertTrue(it, it in decl) }
        // the originals keep working: Text correction still defines and lists them
        assertTrue(listed.containsAll(setOf("Settings.PREF_SHOW_SUGGESTIONS", "AlwaysOnSuggestions.PREF")))
    }

    @Test fun alwaysOnIsTheFirstSettingOfSuggestions() {
        val d = File(kb, "settings/SuggestionSettingsDecl.kt").readText().substringBefore("val LEARNING_KEYS")
        val at = d.indexOf("AlwaysOnSuggestions.PREF")
        assertTrue(at >= 0 && at < d.indexOf("Settings.PREF_SHOW_SUGGESTIONS"))
    }

    @Test fun learningToolsHaveTheDictionaryManagerControlsAndDeclaredSources() {
        val d = File(kb, "settings/SuggestionSettingsDecl.kt").readText()
        val controls = keysIn(d.substringAfter("val LEARNING_KEYS").substringBefore("class Source"))
        assertTrue(controls.containsAll(setOf("AlwaysOnSuggestions.PREF", "Settings.PREF_KEY_USE_PERSONALIZED_DICTS", "Settings.PREF_ALWAYS_INCOGNITO_MODE", "Settings.PREF_ADD_TO_PERSONAL_DICTIONARY")))
        val ids = Regex("""Source\("(\w+)",""").findAll(d).map { it.groupValues[1] }.toList()
        assertEquals(listOf("typed", "contacts", "apps", "clipboard", "personal", "bundled"), ids)
        val screen = File(kb, "settings/screens/SuggestionsScreens.kt").readText()
        // the learned-words manager (add, view, delete = the personal dictionary) is on the page
        assertTrue(screen.contains("SettingsActivity.settingsContainer[SettingsWithoutKey.EDIT_PERSONAL_DICTIONARY]"))
        assertTrue(screen.contains("SuggestionSettingsDecl.SOURCES.forEach") && screen.contains("SuggestionSettingsDecl.LEARNING_KEYS.forEach"))
        assertNotNull(KbTab.WRITER.allPages.firstOrNull { it.route == SettingsDestination.PersonalDictionaries }) // add / view / delete still reachable on its own
    }
}
