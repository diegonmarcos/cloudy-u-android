// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.rememberNavController
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.settings.getTransitionAnimationScale
import helium314.keyboard.settings.screens.AboutScreen
import helium314.keyboard.settings.screens.AdvancedSettingsScreen
import helium314.keyboard.settings.screens.AppearanceScreen
import helium314.keyboard.settings.screens.ColorsScreen
import helium314.keyboard.settings.screens.DebugScreen
import helium314.keyboard.settings.screens.DictionaryScreen
import helium314.keyboard.settings.screens.GestureTypingScreen
import helium314.keyboard.settings.screens.HomeScreen
import helium314.keyboard.settings.screens.LanguageScreen
import helium314.keyboard.settings.screens.MainSettingsScreen
import helium314.keyboard.settings.screens.ThemesScreen
import helium314.keyboard.settings.screens.ThemePageScreen
import helium314.keyboard.settings.screens.KeyboardSettingsScreen
import helium314.keyboard.settings.screens.GifScreen
import helium314.keyboard.settings.screens.StickersScreen
import helium314.keyboard.settings.screens.PersonalDictionariesScreen
import helium314.keyboard.settings.screens.PersonalDictionaryScreen
import helium314.keyboard.settings.screens.PreferencesScreen
import helium314.keyboard.settings.screens.SecondaryLayoutScreen
import helium314.keyboard.settings.screens.SubtypeScreen
import helium314.keyboard.settings.screens.AiRoutingScreen
import helium314.keyboard.settings.screens.AutocompleteScreen
import helium314.keyboard.settings.screens.UpdateScreen
import helium314.keyboard.settings.screens.GrammarCheckScreen
import helium314.keyboard.settings.screens.TextEnhanceScreen
import helium314.keyboard.settings.screens.DraftAnswerScreen
import helium314.keyboard.settings.screens.TextResumeScreen
import helium314.keyboard.settings.screens.SuggestionLearningScreen
import helium314.keyboard.settings.screens.SuggestionsScreen
import helium314.keyboard.settings.screens.TextCorrectionScreen
import helium314.keyboard.settings.screens.ToolbarScreen
import helium314.keyboard.settings.screens.TranslationInfoScreen
import helium314.keyboard.settings.screens.EmojiInfoScreen
import helium314.keyboard.settings.screens.VoiceTranscriptInfoScreen
import helium314.keyboard.settings.screens.ClipboardSettingsScreen
import helium314.keyboard.settings.screens.gesturedata.GestureDataScreen
import helium314.keyboard.settings.screens.gesturedata.ReviewScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@Composable
fun SettingsNavHost(
    onClickBack: () -> Unit,
    startDestination: String? = null,
) {
    val navController = rememberNavController()
    val dir = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val target = SettingsDestination.navTarget.collectAsState()

    // duration does not change when system setting changes, but that's rare enough to not care
    val duration = (250 * getTransitionAnimationScale(LocalContext.current)).toInt()
    val animation = tween<IntOffset>(durationMillis = duration)

    fun goBack() {
        if (!navController.popBackStack()) onClickBack()
    }

    val hostContent: @Composable () -> Unit = {
    NavHost(
        navController = navController,
        startDestination = startDestination ?: SettingsDestination.Home, // #1622: the icon-grid Home Page
        enterTransition = { slideInHorizontally(initialOffsetX = { +it * dir }, animationSpec = animation) },
        exitTransition = { slideOutHorizontally(targetOffsetX = { -it * dir }, animationSpec = animation) },
        popEnterTransition = { slideInHorizontally(initialOffsetX = { -it * dir }, animationSpec = animation) },
        popExitTransition = { slideOutHorizontally(targetOffsetX = { +it * dir }, animationSpec = animation) }
    ) {
        composable(SettingsDestination.Home) { // #1622: icon-grid Home Page, the Config icon's new landing screen
            val host = KeyboardSettingsExtras.home // #2499 the host app's generated Home grid
            if (host != null) host { route -> navController.navigate(route) } else HomeScreen(
                onOpen = { route -> navController.navigate(route) },
                onClickBack = ::goBack,
            )
        }
        composable(SettingsDestination.HostPage) { entry -> // #1652 a page the host app draws (libs:writer-ui's Writer pages)
            KeyboardSettingsExtras.hostPage?.invoke(entry.arguments?.getString("id") ?: "")
        }
        composable(SettingsDestination.Themes) { // #1622 / #1665: Themes picker (Default | Dev)
            ThemesScreen(onClickBack = ::goBack, onOpenTheme = { navController.navigate(it.route) })
        }
        composable(SettingsDestination.ThemeDefault) { // #1665 Keyboard > Themes > Default
            ThemePageScreen(KbThemePreset.DEFAULT, onClickBack = ::goBack, onOpenAppearance = { navController.navigate(SettingsDestination.Appearance) })
        }
        composable(SettingsDestination.ThemeDev) { // #1665 Keyboard > Themes > Dev
            ThemePageScreen(KbThemePreset.DEV, onClickBack = ::goBack)
        }
        composable(SettingsDestination.ThemeUnexpected) { // Keyboard > Themes > Unexpected
            ThemePageScreen(KbThemePreset.UNEXPECTED, onClickBack = ::goBack)
        }
        composable(SettingsDestination.KeyboardSettings) { // #1665 Keyboard > Settings
            KeyboardSettingsScreen(onClickBack = ::goBack, onOpen = { navController.navigate(it) })
        }
        composable(SettingsDestination.Gif) { // #1665 Mediaboards > GIF
            GifScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Stickers) { // #1665 Mediaboards > Stickers
            StickersScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Settings) {
            MainSettingsScreen(
                onClickAbout = { navController.navigate(SettingsDestination.About) },
                onClickTextCorrection = { navController.navigate(SettingsDestination.TextCorrection) },
                onClickGrammarCheck = { navController.navigate(SettingsDestination.GrammarCheck) }, // SuperApp patch 0002
                onClickClipboard = { navController.navigate(SettingsDestination.Clipboard) },
                onClickAutocomplete = { navController.navigate(SettingsDestination.Autocomplete) }, // #1077
                onClickTranslation = { navController.navigate(SettingsDestination.Translation) },
                onClickEmoji = { navController.navigate(SettingsDestination.Emoji) },
                onClickVoiceTranscript = { navController.navigate(SettingsDestination.VoiceTranscript) },
                onClickTextEnhance = { navController.navigate(SettingsDestination.TextEnhance) }, // SuperApp addition
                onClickDraftAnswer = { navController.navigate(SettingsDestination.DraftAnswer) }, // #1384
                onClickAiRouting = { navController.navigate(SettingsDestination.AiRouting) }, // SuperApp addition
                onClickUpdate = { navController.navigate(SettingsDestination.Update) }, // #776
                onClickPreferences = { navController.navigate(SettingsDestination.Preferences) },
                onClickToolbar = { navController.navigate(SettingsDestination.Toolbar) },
                onClickGestureTyping = { navController.navigate(SettingsDestination.GestureTyping) },
                onClickDataGathering = { navController.navigate(SettingsDestination.DataGathering) },
                onClickAdvanced = { navController.navigate(SettingsDestination.Advanced) },
                onClickAppearance = { navController.navigate(SettingsDestination.Appearance) },
                onClickLanguage = { navController.navigate(SettingsDestination.Languages) },
                onClickLayouts = { navController.navigate(SettingsDestination.Layouts) },
                onClickDictionaries = { navController.navigate(SettingsDestination.Dictionaries) },
                onClickBack = ::goBack,
            )
        }
        composable(SettingsDestination.About) {
            AboutScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Update) { // #776 Config ▸ Update
            UpdateScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.TextCorrection) {
            TextCorrectionScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.GrammarCheck) { // SuperApp addition (patch 0002)
            GrammarCheckScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Autocomplete) { // #1077
            AutocompleteScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Clipboard) {
            ClipboardSettingsScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Translation) {
            TranslationInfoScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Emoji) {
            EmojiInfoScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.VoiceTranscript) {
            VoiceTranscriptInfoScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.TextEnhance) { // SuperApp addition
            TextEnhanceScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.DraftAnswer) { // #1384
            DraftAnswerScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.AiRouting) { // SuperApp addition
            AiRoutingScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.TextResume) { // SuperApp addition
            TextResumeScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Preferences) {
            PreferencesScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Toolbar) {
            ToolbarScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.GestureTyping) {
            GestureTypingScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.DataGathering) {
            GestureDataScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.DataReview) {
            ReviewScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Advanced) {
            AdvancedSettingsScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Debug) {
            DebugScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Appearance) {
            AppearanceScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.PersonalDictionary + "{locale}") {
            val locale = it.arguments?.getString("locale")?.takeIf { loc -> loc.isNotBlank() }?.constructLocale()
            PersonalDictionaryScreen(
                onClickBack = ::goBack,
                locale = locale
            )
        }
        composable(SettingsDestination.PersonalDictionaries) {
            PersonalDictionariesScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Languages) {
            LanguageScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Suggestions) {
            SuggestionsScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.SuggestionLearning) {
            SuggestionLearningScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Dictionaries) {
            DictionaryScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Layouts) {
            SecondaryLayoutScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Colors + "{theme}") {
            ColorsScreen(isNight = false, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        composable(SettingsDestination.ColorsNight + "{theme}") {
            ColorsScreen(isNight = true, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        composable(SettingsDestination.Subtype + "{subtype}") {
            SubtypeScreen(initialSubtype = it.arguments?.getString("subtype")!!.toSettingsSubtype(), onClickBack = ::goBack)
        }
    }
    }
    // #1651: the host app's chrome (the fleet default top + bottom nav bars) wraps the pages; none registered = the bare NavHost
    val chrome = KeyboardSettingsExtras.chrome
    if (chrome == null) hostContent() else {
        val route by navController.currentBackStackEntryAsState()
        // #1698 a host page's destination route is the PATTERN "host/{id}": resolve it to "host/<id>" so the chrome finds its tab
        // (Writer) and its strip; every other route is already literal
        val shown = route?.destination?.route?.let { dest ->
            if (dest == SettingsDestination.HostPage) route?.arguments?.getString("id")?.let { SettingsDestination.hostRoute(it) } ?: dest else dest
        }
        chrome(shown, { r -> navController.navigate(r) { launchSingleTop = true } }, hostContent)
    }
    if (target.value != SettingsDestination.Settings/* && target.value != navController.currentBackStackEntry?.destination?.route*/)
        navController.navigate(route = target.value)
}

object SettingsDestination {
    const val Home = "home" // #1622: icon-grid Home Page (the Config icon opens this)
    const val Themes = "themes" // #1622: Themes picker
    const val ThemeDefault = "themes/default" // #1665 the Default theme's page
    const val ThemeDev = "themes/dev" // #1665 the Dev theme's page
    const val ThemeUnexpected = "themes/unexpected" // the Unexpected theme's page
    const val KeyboardSettings = "kb_settings" // #1665 Keyboard > Settings
    const val Gif = "gif_info" // #1665 Mediaboards > GIF
    const val Stickers = "stickers_info" // #1665 Mediaboards > Stickers
    const val Settings = "settings"
    const val HostPage = "host/{id}" // #1652 the host's own pages
    fun hostRoute(id: String) = "host/$id"
    const val About = "about"
    const val TextCorrection = "text_correction"
    const val GrammarCheck = "grammar_check" // SuperApp addition (patch 0002)
    const val Clipboard = "clipboard" // SuperApp addition
    const val Autocomplete = "autocomplete" // #1077
    const val Translation = "translation_info" // SuperApp addition
    const val Emoji = "emoji_info" // SuperApp addition
    const val VoiceTranscript = "voice_transcript_info" // SuperApp addition
    const val TextEnhance = "text_enhance" // SuperApp addition
    const val DraftAnswer = "draft_answer" // #1384
    // "Resume" is the owner's name for SUMMARISE, not a CV and not resuming anything.
    const val TextResume = "text_resume" // SuperApp addition
    const val AiRouting = "ai_routing" // SuperApp addition
    const val Update = "update" // #776 Config ▸ Update
    const val Preferences = "preferences"
    const val Toolbar = "toolbar"
    const val GestureTyping = "gesture_typing"
    const val DataGathering = "data_gathering" // remove when data gathering phase is done (end of 2026 latest)
    const val DataReview = "data_review" // remove when data gathering phase is done (end of 2026 latest)
    const val Advanced = "advanced"
    const val Debug = "debug"
    const val Appearance = "appearance"
    const val Colors = "colors/"
    const val ColorsNight = "colors_night/"
    const val PersonalDictionaries = "personal_dictionaries"
    const val PersonalDictionary = "personal_dictionary/"
    const val Languages = "languages"
    const val Subtype = "subtype/"
    const val Layouts = "layouts"
    const val Dictionaries = "dictionaries"
    const val Suggestions = "suggestions" // #1992 Writer > Configs Writer > Suggestions
    const val SuggestionLearning = "suggestion_learning" // #1992 the learning tools
    /** #1665 the route of [preset]'s own page. */
    fun themeRoute(preset: KbThemePreset): String = when (preset) {
        KbThemePreset.DEV -> ThemeDev
        KbThemePreset.UNEXPECTED -> ThemeUnexpected
        KbThemePreset.DEFAULT -> ThemeDefault
    }
    val navTarget = MutableStateFlow(Settings)

    /**
     * The screens another app may open this one AT, by name, and the ONLY ones.
     *
     * SettingsActivity is exported (it is the keyboard's launcher icon), so the screen
     * name arrives from outside and cannot be trusted to be one of the routes above. An
     * allowlist rather than a blocklist: a route added later is unreachable from outside
     * until somebody puts it here on purpose, which is the safe direction for a default.
     *
     * These four are the Text tools' settings. cloud-mail's Configs list them under
     * "Text" and opens THESE pages rather than rebuilding them, so there is one copy of
     * each page on the device and one store behind it — the settings a user changes from
     * mail are the keyboard's own, because they are literally the keyboard's screens.
     *
     * Keyed by name so the caller does not have to know the route string: a route is an
     * internal detail and renaming one must not break another app's intent.
     */
    val external: Map<String, String> = mapOf(
        "ai_routing" to AiRouting,
        "text_enhance" to TextEnhance,
        "text_resume" to TextResume,
        "translation" to Translation,
        "grammar_check" to GrammarCheck,
        "draft_answer" to DraftAnswer,
        "about" to About, // #1665 the Configs page's keyboard tab rows
        "update" to Update,
        "all_settings" to Settings, // #1651 the Config page's keyboard tab opens the grouped All settings (#1650)
    )

    /** The route [name] asks for, or null when it is not one another app may reach. */
    fun externalRoute(name: String?): String? = name?.let {
        // #1707 the Writer: any fleet app that used to open the standalone Cloud Writer opens the keyboard's Writer tab (its landing page).
        // Resolved at call time, not in [external]: KbTab's pages are built from this object's routes, so naming it in the map's initialiser
        // would make the two initialise each other.
        external[it] ?: if (it == "writer") KbTab.WRITER.route else if (it == "writer_configs") hostRoute("settings")
        else if (it == "handwrite") KbTab.HANDWRITE.route /* #1781 the HandWrite tab's landing page */
        else if (it == "grabber") KbTab.GRABBER.route /* #1754 the Grabber tab's landing page, Text Selection */
        else if (it == "grabber_screen") hostRoute("grabber.screen") /* #1754 Grabber > Screen Selection */ else null
    }


    private val navScope = CoroutineScope(Dispatchers.Default)
    fun navigateTo(target: String) {
        if (navTarget.value == target) {
            // triggers recompose twice, but that's ok as it's a rare event
            navTarget.value = Settings
            navScope.launch { delay(10); navTarget.value = target }
        } else
            navTarget.value = target
        navScope.launch { delay(50); navTarget.value = Settings }
    }
}
