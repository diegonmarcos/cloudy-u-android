// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.AlwaysOnSuggestions
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings

/**
 * #1992 Writer > Configs Writer > Suggestions, declared once: [ITEMS] is the FULL set of suggestion / correction / learning settings (every
 * setting Text correction defines, the #1990 always-on toggle first), [LEARNING_KEYS] the per-field learning controls, [SOURCES] the learning
 * sources. The page only SURFACES these settings (same keys, same stored values), so the originals in Text correction keep working. A test
 * pins that nothing Text correction defines is missing here.
 */
object SuggestionSettingsDecl {
    /** Section headers (string resources) and setting keys, in display order. */
    val ITEMS: List<Any> = listOf(
        R.string.settings_category_suggestions,
        AlwaysOnSuggestions.PREF,
        Settings.PREF_SHOW_SUGGESTIONS,
        Settings.PREF_ALWAYS_SHOW_SUGGESTIONS,
        Settings.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT,
        Settings.PREF_CENTER_SUGGESTION_TEXT_TO_ENTER,
        Settings.PREF_SUGGEST_EMOJIS,
        Settings.PREF_INLINE_EMOJI_SEARCH,
        Settings.PREF_KEY_USE_PERSONALIZED_DICTS,
        Settings.PREF_BIGRAM_PREDICTIONS,
        Settings.PREF_SUGGEST_PUNCTUATION,
        Settings.PREF_PUNCTUATION_SUGGESTIONS,
        Settings.PREF_SUGGEST_CLIPBOARD_CONTENT,
        Settings.PREF_USE_CONTACTS,
        Settings.PREF_USE_APPS,
        Settings.PREF_ADD_TO_PERSONAL_DICTIONARY,
        Settings.PREF_SPELLCHECK_SUGGEST,
        SettingsWithoutKey.EDIT_PERSONAL_DICTIONARY,
        R.string.settings_category_correction,
        Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE,
        Settings.PREF_MORE_AUTO_CORRECTION,
        Settings.PREF_AUTOCORRECT_SHORTCUTS,
        Settings.PREF_AUTO_CORRECT_CONFIDENCE,
        Settings.PREF_BACKSPACE_REVERTS_AUTOCORRECT,
        Settings.PREF_AUTO_CAP,
        R.string.settings_category_space,
        Settings.PREF_KEY_USE_DOUBLE_SPACE_PERIOD,
        Settings.PREF_AUTOSPACE_AFTER_PUNCTUATION,
        Settings.PREF_AUTOSPACE_AFTER_SUGGESTION,
        Settings.PREF_AUTOSPACE_BEFORE_GESTURE_TYPING,
        Settings.PREF_AUTOSPACE_AFTER_GESTURE_TYPING,
        Settings.PREF_SHIFT_REMOVES_AUTOSPACE,
    )

    /** The per-field learning controls of the learning-tools page: what learns, and in which fields. */
    val LEARNING_KEYS: List<String> = listOf(
        AlwaysOnSuggestions.PREF,
        Settings.PREF_KEY_USE_PERSONALIZED_DICTS,
        Settings.PREF_ALWAYS_INCOGNITO_MODE,
        Settings.PREF_ADD_TO_PERSONAL_DICTIONARY,
    )

    /** One thing the keyboard learns words from. [prefKey] is the setting that switches it (null = always on). */
    class Source(val id: String, val label: String, val summary: String, val prefKey: String?, val default: Boolean)

    /** The declared learning sources, shown with their live state. */
    val SOURCES: List<Source> = listOf(
        Source("typed", "Words you type", "Every word you commit is learnt into the personalised dictionary, in every field while Make Suggestions Always on is on.", Settings.PREF_KEY_USE_PERSONALIZED_DICTS, Defaults.PREF_KEY_USE_PERSONALIZED_DICTS),
        Source("contacts", "Contacts", "Names from your contacts are suggested as words.", Settings.PREF_USE_CONTACTS, Defaults.PREF_USE_CONTACTS),
        Source("apps", "Installed apps", "App names are suggested as words.", Settings.PREF_USE_APPS, Defaults.PREF_USE_APPS),
        Source("clipboard", "Clipboard", "The text you just copied is offered as a suggestion.", Settings.PREF_SUGGEST_CLIPBOARD_CONTENT, Defaults.PREF_SUGGEST_CLIPBOARD_CONTENT),
        Source("personal", "Personal dictionary", "Words you added by hand or accepted into the dictionary (add, view and delete them in Learned words).", null, true),
        Source("bundled", "Language dictionaries", "The dictionaries of your enabled languages, plus any you added under Dictionary.", null, true),
    )
}
