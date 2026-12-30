// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.store

import helium314.keyboard.FakePrefs
import helium314.keyboard.latin.settings.DebugSettings
import helium314.keyboard.latin.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the settings keep their names on disk (frozen from the Java literals they were before the move) and both stores answer alike. */
class KeyboardPrefKeysParityTest {

    @Test fun everyKeyKeepsItsName() {
        val now = listOf(Settings::class.java, DebugSettings::class.java).flatMap { type ->
            type.fields.filter { it.name.startsWith("PREF") && it.type == String::class.java }
                .map { "${type.simpleName}.${it.name}=${it.get(null)}" }
        }
        assertEquals(frozen.sorted(), now.sorted())
        // the shared declaration holds exactly those names
        val shared = KeyboardPrefKeys::class.java.fields.filter { it.type == String::class.java }.map { "${it.name}=${it.get(null)}" }
        assertEquals(frozen.map { it.substringAfter('.') }.sorted(), shared.sorted())
    }

    @Test fun thePhoneStoreWritesTheNativeTypesUnderTheSameKeys() {
        val prefs = FakePrefs()
        write(SharedPreferencesKeyboardPrefs(prefs))
        assertEquals(mapOf("b" to true, "i" to 7, "l" to 8L, "f" to 0.24f, "s" to "x", "set" to setOf("a", "b;c")), prefs.data)
    }

    @Test fun bothStoresAnswerAlike() {
        for (store in listOf(SharedPreferencesKeyboardPrefs(FakePrefs()), TextKeyboardPrefs(MapKeyboardText()))) {
            assertFalse(store.contains("b"))
            assertEquals(3, store.getInt("i", 3))
            assertEquals(0.5f, store.getFloat("f", 0.5f))
            write(store)
            assertEquals(true, store.getBoolean("b", false))
            assertEquals(7, store.getInt("i", 0))
            assertEquals(8L, store.getLong("l", 0L))
            assertEquals(0.24f, store.getFloat("f", 0f))
            assertEquals("x", store.getString("s", ""))
            assertEquals(setOf("b", "i", "l", "f", "s", "set"), store.keys())
            store.remove("b")
            assertFalse(store.contains("b"))
            assertTrue(store.contains("i"))
        }
        // FakePrefs keeps no string sets on read, so the set round trip is the browser store's
        val web = TextKeyboardPrefs(MapKeyboardText()).also(::write)
        assertEquals(setOf("a", "b;c"), web.getStringSet("set", emptySet()))
    }

    private fun write(store: KeyboardPrefs) {
        store.putBoolean("b", true)
        store.putInt("i", 7)
        store.putLong("l", 8L)
        store.putFloat("f", 0.24f)
        store.putString("s", "x")
        store.putStringSet("set", setOf("a", "b;c"))
    }

    private val frozen = listOf(
        "Settings.PREF_THEME_STYLE=theme_style",
        "Settings.PREF_ICON_STYLE=icon_style",
        "Settings.PREF_THEME_COLORS=theme_colors",
        "Settings.PREF_THEME_COLORS_NIGHT=theme_colors_night",
        "Settings.PREF_THEME_KEY_BORDERS=theme_key_borders",
        "Settings.PREF_THEME_DAY_NIGHT=theme_auto_day_night",
        "Settings.PREF_USER_COLORS_PREFIX=user_colors_",
        "Settings.PREF_USER_ALL_COLORS_PREFIX=user_all_colors_",
        "Settings.PREF_USER_MORE_COLORS_PREFIX=user_more_colors_",
        "Settings.PREF_CUSTOM_ICON_NAMES=custom_icon_names",
        "Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES=toolbar_custom_key_codes",
        "Settings.PREF_LAYOUT_PREFIX=layout_",
        "Settings.PREF_AUTO_CAP=auto_cap",
        "Settings.PREF_VIBRATE_ON=vibrate_on",
        "Settings.PREF_VIBRATE_IN_DND_MODE=vibrate_in_dnd_mode",
        "Settings.PREF_SOUND_ON=sound_on",
        "Settings.PREF_SUGGEST_EMOJIS=suggest_emojis",
        "Settings.PREF_INLINE_EMOJI_SEARCH=inline_emoji_search",
        "Settings.PREF_SHOW_EMOJI_DESCRIPTIONS=show_emoji_descriptions",
        "Settings.PREF_POPUP_ON=popup_on",
        "Settings.PREF_AUTO_CORRECTION=auto_correction",
        "Settings.PREF_MORE_AUTO_CORRECTION=more_auto_correction",
        "Settings.PREF_AUTO_CORRECT_CONFIDENCE=auto_correct_confidence",
        "Settings.PREF_AUTOCORRECT_SHORTCUTS=autocorrect_shortcuts",
        "Settings.PREF_BACKSPACE_REVERTS_AUTOCORRECT=backspace_reverts_autocorrect",
        "Settings.PREF_CENTER_SUGGESTION_TEXT_TO_ENTER=center_suggestion_text_to_enter",
        "Settings.PREF_SHOW_SUGGESTIONS=show_suggestions",
        "Settings.PREF_ALWAYS_SHOW_SUGGESTIONS=always_show_suggestions",
        "Settings.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT=always_show_suggestions_except_web_text",
        "Settings.PREF_KEY_USE_PERSONALIZED_DICTS=use_personalized_dicts",
        "Settings.PREF_KEY_USE_DOUBLE_SPACE_PERIOD=use_double_space_period",
        "Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE=block_potentially_offensive",
        "Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY=show_language_switch_key",
        "Settings.PREF_LANGUAGE_SWITCH_KEY=language_switch_key",
        "Settings.PREF_SHOW_EMOJI_KEY=show_emoji_key",
        "Settings.PREF_VARIABLE_TOOLBAR_DIRECTION=var_toolbar_direction",
        "Settings.PREF_ADDITIONAL_SUBTYPES=additional_subtypes",
        "Settings.PREF_ENABLE_SPLIT_KEYBOARD=split_keyboard",
        "Settings.PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE=split_keyboard_landscape",
        "Settings.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED=split_keyboard_folded",
        "Settings.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE=split_keyboard_folded_landscape",
        "Settings.PREF_SPLIT_SPACER_SCALE_PREFIX=split_spacer_scale",
        "Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX=keyboard_height_scale",
        "Settings.PREF_BOTTOM_ROW_SCALE_PREFIX=bottom_row_scale",
        "Settings.PREF_BOTTOM_PADDING_SCALE_PREFIX=bottom_padding_scale",
        "Settings.PREF_SIDE_PADDING_SCALE_PREFIX=side_padding_scale",
        "Settings.PREF_KEY_GAP_SCALE_PREFIX=key_gap_scale",
        "Settings.PREF_FLOATING_HEIGHT_PREFIX=floating_height",
        "Settings.PREF_FLOATING_WIDTH_PREFIX=floating_width",
        "Settings.PREF_FLOATING_ENABLED_PREFIX=floating_enabled",
        "Settings.PREF_FLOATING_POS_X_PREFIX=floating_pos_x",
        "Settings.PREF_FLOATING_POS_Y_PREFIX=floating_pos_y",
        "Settings.PREF_FONT_SCALE=font_scale",
        "Settings.PREF_EMOJI_FONT_SCALE=emoji_font_scale",
        "Settings.PREF_CLIPBOARD_FONT_SCALE=clipboard_font_scale",
        "Settings.PREF_EMOJI_KEY_FIT=emoji_key_fit",
        "Settings.PREF_EMOJI_SKIN_TONE=emoji_skin_tone",
        "Settings.PREF_SPACE_HORIZONTAL_SWIPE=horizontal_space_swipe",
        "Settings.PREF_SPACE_VERTICAL_SWIPE=vertical_space_swipe",
        "Settings.PREF_DELETE_SWIPE=delete_swipe",
        "Settings.PREF_AUTOSPACE_AFTER_PUNCTUATION=autospace_after_punctuation",
        "Settings.PREF_AUTOSPACE_AFTER_SUGGESTION=autospace_after_suggestion",
        "Settings.PREF_AUTOSPACE_AFTER_GESTURE_TYPING=autospace_after_gesture_typing",
        "Settings.PREF_AUTOSPACE_BEFORE_GESTURE_TYPING=autospace_before_gesture_typing",
        "Settings.PREF_SHIFT_REMOVES_AUTOSPACE=shift_removes_autospace",
        "Settings.PREF_ALWAYS_INCOGNITO_MODE=always_incognito_mode",
        "Settings.PREF_BIGRAM_PREDICTIONS=next_word_prediction",
        "Settings.PREF_SUGGEST_PUNCTUATION=suggest_punctuation",
        "Settings.PREF_PUNCTUATION_SUGGESTIONS=punctuation_suggestions",
        "Settings.PREF_SUGGEST_CLIPBOARD_CONTENT=suggest_clipboard_content",
        "Settings.PREF_GESTURE_INPUT=gesture_input",
        "Settings.PREF_VIBRATION_DURATION_SETTINGS=vibration_duration_settings",
        "Settings.PREF_KEYPRESS_SOUND_VOLUME=keypress_sound_volume",
        "Settings.PREF_KEY_LONGPRESS_TIMEOUT=key_longpress_timeout",
        "Settings.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY=enable_emoji_alt_physical_key",
        "Settings.PREF_GESTURE_PREVIEW_TRAIL=gesture_preview_trail",
        "Settings.PREF_GESTURE_FLOATING_PREVIEW_TEXT=gesture_floating_preview_text",
        "Settings.PREF_GESTURE_FLOATING_PREVIEW_DYNAMIC=gesture_floating_preview_dynamic",
        "Settings.PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM=gesture_dynamic_preview_follow_system",
        "Settings.PREF_GESTURE_SPACE_AWARE=gesture_space_aware",
        "Settings.PREF_GESTURE_FAST_TYPING_COOLDOWN=gesture_fast_typing_cooldown",
        "Settings.PREF_GESTURE_TRAIL_FADEOUT_DURATION=gesture_trail_fadeout_duration",
        "Settings.PREF_SHOW_SETUP_WIZARD_ICON=show_setup_wizard_icon",
        "Settings.PREF_USE_CONTACTS=use_contacts",
        "Settings.PREF_USE_APPS=use_apps",
        "Settings.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD=long_press_symbols_for_numpad",
        "Settings.PREF_ONE_HANDED_MODE_PREFIX=one_handed_mode_enabled",
        "Settings.PREF_ONE_HANDED_GRAVITY_PREFIX=one_handed_mode_gravity",
        "Settings.PREF_ONE_HANDED_SCALE_PREFIX=one_handed_mode_scale",
        "Settings.PREF_SHOW_NUMBER_ROW=show_number_row",
        "Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS=show_number_row_in_symbols",
        "Settings.PREF_LOCALIZED_NUMBER_ROW=localized_number_row",
        "Settings.PREF_SHOW_NUMBER_ROW_HINTS=show_number_row_hints",
        "Settings.PREF_CUSTOM_CURRENCY_KEY=custom_currency_key",
        "Settings.PREF_SHOW_HINTS=show_hints",
        "Settings.PREF_POPUP_KEYS_ORDER=popup_keys_order",
        "Settings.PREF_POPUP_KEYS_HINT_ORDER=popup_keys_labels_order",
        "Settings.PREF_SHOW_POPUP_HINTS=show_popup_hints",
        "Settings.PREF_MORE_POPUP_KEYS=more_popup_keys",
        "Settings.PREF_SHOW_TLD_POPUP_KEYS=show_tld_popup_keys",
        "Settings.PREF_SPACE_TO_CHANGE_LANG=prefs_long_press_keyboard_to_change_lang",
        "Settings.PREF_LANGUAGE_SWIPE_DISTANCE=language_swipe_distance",
        "Settings.PREF_TOUCHPAD_SENSITIVITY=touchpad_sensitivity",
        "Settings.PREF_TOUCHPAD_EDGE_SCROLL=touchpad_edge_scroll",
        "Settings.PREF_ENABLE_CLIPBOARD_HISTORY=enable_clipboard_history",
        "Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME=clipboard_history_retention_time",
        "Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST=clipboard_history_pinned_first",
        "Settings.PREF_CLIPBOARD_KEEP_HTML=clipboard_keep_html",
        "Settings.PREF_CLIPBOARD_USE_FILES=clipboard_histor_usey_files",
        "Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT=clipboard_history_files_size_limit",
        "Settings.PREF_ADD_TO_PERSONAL_DICTIONARY=add_to_personal_dictionary",
        "Settings.PREF_NAVBAR_COLOR=navbar_color",
        "Settings.PREF_ENABLED_SUBTYPES=enabled_subtypes",
        "Settings.PREF_SELECTED_SUBTYPE=selected_subtype",
        "Settings.PREF_URL_DETECTION=url_detection",
        "Settings.PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG=dont_show_missing_dict_dialog",
        "Settings.PREF_QUICK_PIN_TOOLBAR_KEYS=quick_pin_toolbar_keys",
        "Settings.PREF_SECOND_ROW_TOOLBAR_KEYS=pinned_toolbar_keys",
        "Settings.PREF_TOOLBAR_LAYOUT_REVISION=toolbar_layout_revision",
        "Settings.PREF_TOOLBAR_KEYS=toolbar_keys",
        "Settings.PREF_AUTO_SHOW_TOOLBAR=auto_show_toolbar",
        "Settings.PREF_AUTO_HIDE_TOOLBAR=auto_hide_toolbar",
        "Settings.PREF_CLIPBOARD_TOOLBAR_KEYS=clipboard_toolbar_keys",
        "Settings.PREF_ABC_AFTER_EMOJI=abc_after_emoji",
        "Settings.PREF_ABC_AFTER_CLIP=abc_after_clip",
        "Settings.PREF_ABC_AFTER_SYMBOL_SPACE=abc_after_symbol_space",
        "Settings.PREF_ABC_AFTER_NUMPAD_SPACE=abc_after_numpad_space",
        "Settings.PREF_REMOVE_REDUNDANT_POPUPS=remove_redundant_popups",
        "Settings.PREF_SPACE_BAR_TEXT=space_bar_text",
        "Settings.PREF_TIMESTAMP_FORMAT=timestamp_format",
        "Settings.PREF_TOOLBAR_MODE=toolbar_mode",
        "Settings.PREF_TOOLBAR_HIDING_GLOBAL=toolbar_hiding_global",
        "Settings.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE=toolbar_swipe_down_to_hide",
        "Settings.PREF_SPELLCHECK_SUGGEST=spellcheck_suggest",
        "Settings.PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD=only_toolbar_with_hw_keyboard",
        "Settings.PREF_EMOJI_MAX_SDK=emoji_max_sdk",
        "Settings.PREF_EMOJI_RECENT_KEYS=emoji_recent_keys",
        "Settings.PREF_EMOJI_PINNED_KEYS=emoji_pinned_keys",
        "Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_ID=last_shown_emoji_category_id",
        "Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID=last_shown_emoji_category_page_id",
        "Settings.PREF_GRAMMAR_CHECK_ENABLED=grammar_check_enabled",
        "Settings.PREF_GRAMMAR_FIX_CAPITALIZE_I=grammar_fix_capitalize_i",
        "Settings.PREF_GRAMMAR_FIX_SENTENCE_CAPS=grammar_fix_sentence_caps",
        "Settings.PREF_GRAMMAR_FIX_REPEATED_WORDS=grammar_fix_repeated_words",
        "Settings.PREF_GRAMMAR_MODE=grammar_mode",
        "Settings.PREF_GRAMMAR_CHECK_MODE=grammar_check_mode",
        "Settings.PREF_DEFAULTS_REVISION=defaults_revision",
        "Settings.PREF_GRAMMAR_REMOTE_URL=grammar_remote_url",
        "Settings.PREF_GRAMMAR_PT_VARIANT=grammar_pt_variant",
        "Settings.PREF_GRAMMAR_NGRAM_URL=grammar_ngram_url",
        "Settings.PREF_AI_PROVIDER=ai_provider",
        "Settings.PREF_AI_TOKEN_PREFIX=ai_token_",
        "Settings.PREF_AI_MODEL_PREFIX=ai_model_",
        "Settings.PREF_AI_PRICING_PREFIX=ai_pricing_",
        "Settings.PREF_ENHANCE_STYLE=enhance_style",
        "Settings.PREF_ENHANCE_TOOLBAR_KEY=enhance_toolbar_key",
        "Settings.PREF_ENHANCE_SCOPE=enhance_scope",
        "Settings.PREF_ENHANCE_AUTO_PASTE=enhance_auto_paste",
        "Settings.PREF_ENHANCE_TONE=enhance_tone",
        "Settings.PREF_ENHANCE_LENGTH=enhance_length",
        "Settings.PREF_ENHANCE_LANGUAGE=enhance_language",
        "Settings.PREF_ENHANCE_TEST=enhance_test",
        "Settings.PREF_SUMMARY_STYLE=summary_style",
        "Settings.PREF_SUMMARY_PROMPT=summary_prompt",
        "Settings.PREF_SUMMARY_TEST=summary_test",
        "Settings.PREF_ENHANCE_PROMPT=enhance_prompt",
        "Settings.PREF_ANSWER_TONE=answer_tone",
        "Settings.PREF_ANSWER_LENGTH=answer_length",
        "Settings.PREF_ANSWER_LANGUAGE=answer_language",
        "Settings.PREF_ANSWER_TOOLBAR_KEY=answer_toolbar_key",
        "Settings.PREF_ANSWER_PROMPT=answer_prompt",
        "Settings.PREF_ANSWER_MODEL=answer_model_in_use",
        "Settings.PREF_AI_PREAMBLE=ai_preamble",
        "Settings.PREF_VERSION_CODE=version_code",
        "Settings.PREF_LIBRARY_CHECKSUM=lib_checksum",
        "Settings.PREF_SAVE_SUBTYPE_PER_APP=save_subtype_per_app",
        "Settings.PREF_SAVED_APP_SUBTYPE_PREFIX=saved_app_subtype_",
        "DebugSettings.PREF_DEBUG_MODE=debug_mode",
        "DebugSettings.PREF_FORCE_NON_DISTINCT_MULTITOUCH=force_non_distinct_multitouch",
        "DebugSettings.PREF_SLIDING_KEY_INPUT_PREVIEW=sliding_key_input_preview",
        "DebugSettings.PREF_SHOW_DEBUG_SETTINGS=show_debug_settings",
        "DebugSettings.PREF_KEY_DUMP_DICT_PREFIX=dump_dictionaries",
        "DebugSettings.PREF_SHOW_SUGGESTION_INFOS=show_suggestion_infos",
    )
}
