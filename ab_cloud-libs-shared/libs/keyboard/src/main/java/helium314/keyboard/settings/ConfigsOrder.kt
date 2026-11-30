// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

/**
 * #1077: the order of the keyboard's own entries at the top of Configs, declared once. The screen draws them in
 * this order and a test pins it, so a page cannot drift to another position by an edit elsewhere.
 * Toolbar is first, Autocomplete sits right after Clipboard. #1384: Draft Answer sits right after Text Enhancement. #1413: Dev Keyboard sits before Android settings.
 */
enum class ConfigsEntry { TOOLBAR, CLIPBOARD, AUTOCOMPLETE, EMOJI, TRANSLATION, TEXT_ENHANCE, DRAFT_ANSWER, GRAMMAR_CHECK, VOICE_TRANSCRIPT, AI_ROUTING, DEV_KEYBOARD, ANDROID_SETTINGS, UPDATE }

/**
 * #1650: every subpage of the "All settings" screen, each under exactly ONE of the three [HomeGroup] sections
 * (Keyboard / Text / Configs). The screen draws section by section from this list, so a page cannot be left
 * ungrouped; a test pins the full set so a reorg can never drop one. [HOST_EXTRAS] stands for the host app's
 * own entries (Cloud Keyboard: Configs > General / About).
 */
enum class AllSettingsPage(val section: HomeGroup) {
    // Keyboard: mechanics, layouts, gestures, look
    TOOLBAR(HomeGroup.KEYBOARD), EMOJI(HomeGroup.KEYBOARD), DEV_KEYBOARD(HomeGroup.KEYBOARD),
    LANGUAGES(HomeGroup.KEYBOARD), SECONDARY_LAYOUTS(HomeGroup.KEYBOARD), APPEARANCE(HomeGroup.KEYBOARD),
    PREFERENCES(HomeGroup.KEYBOARD), GESTURE_TYPING(HomeGroup.KEYBOARD), DATA_GATHERING(HomeGroup.KEYBOARD),
    // Text: behaviour of the text itself
    CLIPBOARD(HomeGroup.TEXT), AUTOCOMPLETE(HomeGroup.TEXT), TEXT_CORRECTION(HomeGroup.TEXT), DICTIONARIES(HomeGroup.TEXT),
    TRANSLATION(HomeGroup.TEXT), TEXT_ENHANCE(HomeGroup.TEXT), DRAFT_ANSWER(HomeGroup.TEXT),
    GRAMMAR_CHECK(HomeGroup.TEXT), VOICE_TRANSCRIPT(HomeGroup.TEXT),
    // Configs: app / meta
    AI_ROUTING(HomeGroup.CONFIGS), ANDROID_SETTINGS(HomeGroup.CONFIGS), UPDATE(HomeGroup.CONFIGS),
    HOST_EXTRAS(HomeGroup.CONFIGS), ADVANCED(HomeGroup.CONFIGS), ABOUT(HomeGroup.CONFIGS);

    companion object {
        fun of(section: HomeGroup): List<AllSettingsPage> = entries.filter { it.section == section }
    }

    /**
     * #1665 where this former All settings page lives in the app's nav: exactly one home (a bottom tab, or Configs) and the id of
     * the page there (a [NavPageDecl.id] of that [KbTab], or a row of the Configs page's keyboard tab, [KbHome.CONFIGS]).
     */
    val home: Pair<KbHome, String> get() = when (this) {
        TOOLBAR -> KbHome.KEYBOARD to "toolbar"
        DEV_KEYBOARD -> KbHome.KEYBOARD to "themes_dev"
        LANGUAGES -> KbHome.KEYBOARD to "languages"
        SECONDARY_LAYOUTS -> KbHome.KEYBOARD to "secondary_layouts"
        APPEARANCE -> KbHome.KEYBOARD to "appearance"
        PREFERENCES -> KbHome.KEYBOARD to "preferences"
        GESTURE_TYPING -> KbHome.KEYBOARD to "gesture_typing"
        DATA_GATHERING -> KbHome.KEYBOARD to "data_gathering"
        ADVANCED -> KbHome.KEYBOARD to "advanced"
        EMOJI -> KbHome.MEDIABOARDS to "emojis"
        CLIPBOARD -> KbHome.TEXTBOARDS to "clipboard"
        AUTOCOMPLETE -> KbHome.WRITER to "autocomplete"
        TEXT_CORRECTION -> KbHome.WRITER to "text_correction"
        DICTIONARIES -> KbHome.WRITER to "dictionary"
        TRANSLATION -> KbHome.WRITER to "kb_translator"
        TEXT_ENHANCE -> KbHome.WRITER to "kb_writing_tools"
        DRAFT_ANSWER -> KbHome.WRITER to "kb_drafter"
        GRAMMAR_CHECK -> KbHome.WRITER to "kb_grammar"
        VOICE_TRANSCRIPT -> KbHome.WRITER to "voice_transcription_settings"
        AI_ROUTING -> KbHome.WRITER to "kb_ai_routing"
        ANDROID_SETTINGS -> KbHome.CONFIGS to "android_settings"
        UPDATE -> KbHome.CONFIGS to "update"
        HOST_EXTRAS -> KbHome.CONFIGS to "host_extras"
        ABOUT -> KbHome.CONFIGS to "about"
    }
}

/** #1665 the homes of the app's nav: the bottom tabs (#1754 five, Grabber after Writer) plus Configs (the top bar's Configs icon, fleet default page). */
enum class KbHome { HOME, KEYBOARD, HANDWRITE, WRITER, GRABBER, MEDIABOARDS, TEXTBOARDS, CONFIGS;
    /** The bottom tab of this home; null for Configs. */
    val tab: KbTab? get() = KbTab.entries.firstOrNull { it.name == name }
}

/** #1990 "suggestions_always_on" is the first row: the Make Suggestions Always on toggle, above every other entry. #1665 the rows of the Configs page's keyboard tab (KeyboardConfigsTabBody): the Configs-homed pages, then the grouped All settings. */
val keyboardConfigsRows: List<String> = listOf("suggestions_always_on", "android_settings", "update", "about", "host_extras", "all_settings")

/** #1653 one page of the settings nav: [route] is an existing settings screen; [children] are its sub-pages (the top bar's dropdown). */
class NavPageDecl(val id: String, val label: String, val route: String, val children: List<NavPageDecl> = emptyList()) {
    fun flatten(): List<NavPageDecl> = listOf(this) + children.flatMap { it.flatten() }
}

/**
 * #1653 the settings' nav, declared once: the bottom tabs in order, Keyboard / Writer / Grabber / Mediaboards / Textboards (#1754 added
 * Grabber right after Writer; supersedes the #1651 five). Each tab's [pages] are its sub-pages, reached from the fleet top bar; every page opens an existing screen, so
 * nothing is removed, only re-homed. [icon] is a libs:ui-icons catalog key. The Writer tab holds the keyboard's own writing tools
 * from libs:writer-ui (cloud-writer's pages, #1652), plus Voice Transcription and Dictionary.
 */
enum class KbTab(val id: String, val label: String, val icon: String, val pages: List<NavPageDecl>) {
    // #1991 Home: the first icon of the bottom nav; its one page is the Configs home page (KeyboardConfigsTabBody), drawn by the host app
    HOME("home", "Home", "home", listOf(
        NavPageDecl("home_configs", "Home", SettingsDestination.hostRoute("kb.home")),
    )),
    KEYBOARD("keyboard", "Keyboard", "apps", listOf(
        // #1665 the picker, then each theme's own page (preview, use it, what it sets)
        NavPageDecl("themes", "Themes", SettingsDestination.Themes, listOf(
            NavPageDecl(KbThemePreset.DEFAULT.pageId, "Default", KbThemePreset.DEFAULT.route),
            NavPageDecl(KbThemePreset.DEV.pageId, "Dev", KbThemePreset.DEV.route),
            NavPageDecl(KbThemePreset.UNEXPECTED.pageId, "Unexpected", KbThemePreset.UNEXPECTED.route))),
        // #1665 Settings = every keyboard / theme setting on one page (KeyboardSettingsScreen); the full pages fold under it
        NavPageDecl("settings", "Settings", SettingsDestination.KeyboardSettings, listOf(
            NavPageDecl("appearance", "Appearance", SettingsDestination.Appearance),
            NavPageDecl("advanced", "Advanced", SettingsDestination.Advanced),
            NavPageDecl("preferences", "Preferences", SettingsDestination.Preferences),
            NavPageDecl("gesture_typing", "Gesture typing", SettingsDestination.GestureTyping),
            NavPageDecl("data_gathering", "Gesture data", SettingsDestination.DataGathering),
            // #1993 the Writer's Theme (light / dark / system) lives in the main keyboard config now, out of the Writer
            NavPageDecl("writer_theme", "Writer theme", SettingsDestination.hostRoute("configs.appearance")))),
        NavPageDecl("languages", "Languages", SettingsDestination.Languages, listOf(
            NavPageDecl("secondary_layouts", "Secondary layouts", SettingsDestination.Layouts))),
        NavPageDecl("toolbar", "Toolbar", SettingsDestination.Toolbar),
    )),
    // #1781 HandWrite: handwriting input (ML Kit Digital Ink). Its two pages are drawn by the host app (HandWriteHost): the settings with the
    // per-language model download, and the practice pad. Sits between Keyboard and Writer.
    HANDWRITE("handwrite", "HandWrite", "edit", listOf(
        NavPageDecl("handwrite_settings", "Handwriting", SettingsDestination.hostRoute("handwrite.settings")),
        NavPageDecl("handwrite_practice", "Practice pad", SettingsDestination.hostRoute("handwrite.practice")),
    )),
    WRITER("writer", "Writer", "edit", listOf(
        // #1652 cloud-writer's own pages (libs:writer-ui WriterSurface.Page): its former bottom nav, then Tools and dictation
        // #1698 cloud-writer's own bottom bar, same order and labels (ac_cloud-writer build.json ui.bottom_nav) MINUS Home: the
        // document list is not a Writer sub-page here any more (its content now lives under Voice Transcription, where the text lands)
        NavPageDecl("writer_enhancer", "Enhancer", SettingsDestination.hostRoute("enhancer")),
        NavPageDecl("writer_drafter", "Drafter", SettingsDestination.hostRoute("drafter")),
        NavPageDecl("writer_translator", "Translator", SettingsDestination.hostRoute("translator")),
        NavPageDecl("writer_grammar", "Grammar", SettingsDestination.hostRoute("grammar")),
        NavPageDecl("voice_transcription", "Voice Transcription", SettingsDestination.hostRoute("dictation")),
        // Configs Writer: EVERY config page of Writer, by topic, the very last page of Writer. #1993 the former Tools pages (a second copy of the
        // same topics) are folded in here, each under its topic; Model, OCR and Routes sit inside AI routing; Theme lives in the main Keyboard
        // config (Keyboard > Settings). The landing is the Writer's own configs menu (host page "settings", embedded), never the main keyboard Config menu.
        NavPageDecl("writer_configs", "Configs Writer", SettingsDestination.hostRoute("settings"), listOf(
            // topic: text tools (enhance, draft answer, summarise)
            NavPageDecl("kb_writing_tools", "Text enhancement", SettingsDestination.TextEnhance, listOf(
                NavPageDecl("kb_drafter", "Draft Answer", SettingsDestination.DraftAnswer),
                NavPageDecl("kb_summarise", "Summarise", SettingsDestination.TextResume),
                NavPageDecl("writer_tools_enhance", "Writer enhancement", SettingsDestination.hostRoute("tools.enhance")))),
            // topic: translation
            NavPageDecl("kb_translator", "Translation", SettingsDestination.Translation, listOf(
                NavPageDecl("writer_tools_translation", "Writer translation", SettingsDestination.hostRoute("tools.translation")))),
            // topic: grammar
            NavPageDecl("kb_grammar", "Grammar Check", SettingsDestination.GrammarCheck, listOf(
                NavPageDecl("writer_tools_grammar", "Writer grammar", SettingsDestination.hostRoute("tools.grammar")))),
            // topic: autocomplete and corrections (the Autocomplete page with its user-data tables, Text correction)
            NavPageDecl("autocomplete", "Autocomplete", SettingsDestination.Autocomplete, listOf(
                NavPageDecl("text_correction", "Text correction", SettingsDestination.TextCorrection))),
            // #1992 topic: suggestions, the full set of suggestion Configs (the originals in Text correction keep working) and the learning tools
            NavPageDecl("writer_suggestions", "Suggestions", SettingsDestination.Suggestions, listOf(
                NavPageDecl("suggestion_learning", "Learning tools", SettingsDestination.SuggestionLearning))),
            // topic: voice
            NavPageDecl("voice_transcription_settings", "Voice transcription settings", SettingsDestination.VoiceTranscript),
            // topic: dictionaries
            NavPageDecl("dictionary", "Dictionary", SettingsDestination.Dictionaries, listOf(
                NavPageDecl("personal_dictionary", "Personal dictionary", SettingsDestination.PersonalDictionaries))),
            // topic: AI routing, with the Writer's own routing page, the Model choice, OCR and the Routes (#1993)
            NavPageDecl("kb_ai_routing", "AI routing", SettingsDestination.AiRouting, listOf(
                NavPageDecl("writer_tools_ai_routing", "Writer AI routing", SettingsDestination.hostRoute("tools.ai_routing")),
                NavPageDecl("writer_models", "Model", SettingsDestination.hostRoute("configs.models")),
                NavPageDecl("writer_ocr", "OCR", SettingsDestination.hostRoute("configs.ocr")),
                NavPageDecl("writer_tools_routes", "Routes", SettingsDestination.hostRoute("tools.routes")))))),
    )),
    // #1754 Grabber: the text-selection toolbar entry (ACTION_PROCESS_TEXT) and the screen selection, drawn by the host app's GrabberHost
    GRABBER("grabber", "Grabber", "search", listOf(
        NavPageDecl("grabber_text", "Text Selection", SettingsDestination.hostRoute("grabber.text")),
        NavPageDecl("grabber_screen", "Screen Selection", SettingsDestination.hostRoute("grabber.screen")),
    )),
    MEDIABOARDS("mediaboards", "Mediaboards", "layers", listOf(
        // #1665 three pages of their own: emoji settings, the GIF source + live search, the sticker packs
        NavPageDecl("emojis", "Emojis", SettingsDestination.Emoji),
        NavPageDecl("gif", "GIF", SettingsDestination.Gif),
        NavPageDecl("stickers", "Stickers", SettingsDestination.Stickers),
    )),
    TEXTBOARDS("textboards", "Textboards", "content_paste", listOf(
        // Autocomplete and Text correction moved under Writer > Configs Writer; the Clipboard stays here
        NavPageDecl("clipboard", "Clipboard", SettingsDestination.Clipboard),
        // #1991 Keylogger beside Clipboard: 7-day encrypted local-only log of typed text, drawn by KeyloggerPage (host page kb.keylogger)
        NavPageDecl("keylogger", "Keylogger", SettingsDestination.hostRoute("kb.keylogger")),
    ));

    val allPages: List<NavPageDecl> get() = pages.flatMap { it.flatten() }
    /** The tab's landing route: its first page. */
    val route: String get() = pages.first().route

    companion object {
        fun forRoute(route: String?): KbTab? = entries.firstOrNull { t -> t.allPages.any { it.route == route } }
        fun byId(id: String): KbTab? = entries.firstOrNull { it.id == id }
    }
}
