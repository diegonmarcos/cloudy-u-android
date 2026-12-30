/*
 * Copyright (C) 2013 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin.settings;

import helium314.keyboard.settings.store.KeyboardPrefKeys;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.ContextThemeWrapper;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import helium314.keyboard.compat.ConfigurationCompatKt;
import helium314.keyboard.keyboard.KeyboardActionListener;
import helium314.keyboard.keyboard.internal.PopupKeySpec;
import helium314.keyboard.latin.AudioAndHapticFeedbackManager;
import helium314.keyboard.latin.InputAttributes;
import helium314.keyboard.latin.PunctuationSuggestions;
import helium314.keyboard.latin.R;
import helium314.keyboard.latin.RichInputMethodManager;
import helium314.keyboard.latin.RichInputMethodSubtype;
import helium314.keyboard.latin.common.StringUtils;
import helium314.keyboard.latin.utils.DeviceProtectedUtils;
import helium314.keyboard.latin.utils.FoldableUtils;
import helium314.keyboard.latin.utils.KtxKt;
import helium314.keyboard.latin.utils.LayoutType;
import helium314.keyboard.latin.utils.Log;
import helium314.keyboard.latin.utils.ResourceUtils;
import helium314.keyboard.latin.utils.RunInLocaleKt;
import helium314.keyboard.latin.utils.StatsUtils;
import helium314.keyboard.latin.utils.SubtypeSettings;
import helium314.keyboard.latin.utils.ToolbarKey;
import helium314.keyboard.latin.utils.ToolbarUtilsKt;
import helium314.keyboard.latin.utils.ToolbarMode;

import java.io.File;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;

public final class Settings implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String TAG = Settings.class.getSimpleName();

    // theme-related stuff
    public static final String PREF_THEME_STYLE = KeyboardPrefKeys.PREF_THEME_STYLE;
    public static final String PREF_ICON_STYLE = KeyboardPrefKeys.PREF_ICON_STYLE;
    public static final String PREF_THEME_COLORS = KeyboardPrefKeys.PREF_THEME_COLORS;
    public static final String PREF_THEME_COLORS_NIGHT = KeyboardPrefKeys.PREF_THEME_COLORS_NIGHT;
    public static final String PREF_THEME_KEY_BORDERS = KeyboardPrefKeys.PREF_THEME_KEY_BORDERS;
    public static final String PREF_THEME_DAY_NIGHT = KeyboardPrefKeys.PREF_THEME_DAY_NIGHT;
    public static final String PREF_USER_COLORS_PREFIX = KeyboardPrefKeys.PREF_USER_COLORS_PREFIX;
    public static final String PREF_USER_ALL_COLORS_PREFIX = KeyboardPrefKeys.PREF_USER_ALL_COLORS_PREFIX;
    public static final String PREF_USER_MORE_COLORS_PREFIX = KeyboardPrefKeys.PREF_USER_MORE_COLORS_PREFIX;

    public static final String PREF_CUSTOM_ICON_NAMES = KeyboardPrefKeys.PREF_CUSTOM_ICON_NAMES;
    public static final String PREF_TOOLBAR_CUSTOM_KEY_CODES = KeyboardPrefKeys.PREF_TOOLBAR_CUSTOM_KEY_CODES;
    public static final String PREF_LAYOUT_PREFIX = KeyboardPrefKeys.PREF_LAYOUT_PREFIX;

    public static final String PREF_AUTO_CAP = KeyboardPrefKeys.PREF_AUTO_CAP;
    public static final String PREF_VIBRATE_ON = KeyboardPrefKeys.PREF_VIBRATE_ON;
    public static final String PREF_VIBRATE_IN_DND_MODE = KeyboardPrefKeys.PREF_VIBRATE_IN_DND_MODE;
    public static final String PREF_SOUND_ON = KeyboardPrefKeys.PREF_SOUND_ON;
    public static final String PREF_SUGGEST_EMOJIS = KeyboardPrefKeys.PREF_SUGGEST_EMOJIS;
    public static final String PREF_INLINE_EMOJI_SEARCH = KeyboardPrefKeys.PREF_INLINE_EMOJI_SEARCH;
    public static final String PREF_SHOW_EMOJI_DESCRIPTIONS = KeyboardPrefKeys.PREF_SHOW_EMOJI_DESCRIPTIONS;
    public static final String PREF_POPUP_ON = KeyboardPrefKeys.PREF_POPUP_ON;
    public static final String PREF_AUTO_CORRECTION = KeyboardPrefKeys.PREF_AUTO_CORRECTION;
    public static final String PREF_MORE_AUTO_CORRECTION = KeyboardPrefKeys.PREF_MORE_AUTO_CORRECTION;
    public static final String PREF_AUTO_CORRECT_CONFIDENCE = KeyboardPrefKeys.PREF_AUTO_CORRECT_CONFIDENCE;
    public static final String PREF_AUTOCORRECT_SHORTCUTS = KeyboardPrefKeys.PREF_AUTOCORRECT_SHORTCUTS;
    public static final String PREF_BACKSPACE_REVERTS_AUTOCORRECT = KeyboardPrefKeys.PREF_BACKSPACE_REVERTS_AUTOCORRECT;
    public static final String PREF_CENTER_SUGGESTION_TEXT_TO_ENTER = KeyboardPrefKeys.PREF_CENTER_SUGGESTION_TEXT_TO_ENTER;
    public static final String PREF_SHOW_SUGGESTIONS = KeyboardPrefKeys.PREF_SHOW_SUGGESTIONS;
    public static final String PREF_ALWAYS_SHOW_SUGGESTIONS = KeyboardPrefKeys.PREF_ALWAYS_SHOW_SUGGESTIONS;
    public static final String PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT = KeyboardPrefKeys.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT;
    public static final String PREF_KEY_USE_PERSONALIZED_DICTS = KeyboardPrefKeys.PREF_KEY_USE_PERSONALIZED_DICTS;
    public static final String PREF_KEY_USE_DOUBLE_SPACE_PERIOD = KeyboardPrefKeys.PREF_KEY_USE_DOUBLE_SPACE_PERIOD;
    public static final String PREF_BLOCK_POTENTIALLY_OFFENSIVE = KeyboardPrefKeys.PREF_BLOCK_POTENTIALLY_OFFENSIVE;
    public static final String PREF_SHOW_LANGUAGE_SWITCH_KEY = KeyboardPrefKeys.PREF_SHOW_LANGUAGE_SWITCH_KEY;
    public static final String PREF_LANGUAGE_SWITCH_KEY = KeyboardPrefKeys.PREF_LANGUAGE_SWITCH_KEY;
    public static final String PREF_SHOW_EMOJI_KEY = KeyboardPrefKeys.PREF_SHOW_EMOJI_KEY;
    public static final String PREF_VARIABLE_TOOLBAR_DIRECTION = KeyboardPrefKeys.PREF_VARIABLE_TOOLBAR_DIRECTION;
    public static final String PREF_ADDITIONAL_SUBTYPES = KeyboardPrefKeys.PREF_ADDITIONAL_SUBTYPES;
    public static final String PREF_ENABLE_SPLIT_KEYBOARD = KeyboardPrefKeys.PREF_ENABLE_SPLIT_KEYBOARD;
    public static final String PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE = KeyboardPrefKeys.PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE;
    public static final String PREF_ENABLE_SPLIT_KEYBOARD_FOLDED = KeyboardPrefKeys.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED;
    public static final String PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE = KeyboardPrefKeys.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE;
    public static final String PREF_SPLIT_SPACER_SCALE_PREFIX = KeyboardPrefKeys.PREF_SPLIT_SPACER_SCALE_PREFIX;
    public static final String PREF_KEYBOARD_HEIGHT_SCALE_PREFIX = KeyboardPrefKeys.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX;
    public static final String PREF_BOTTOM_ROW_SCALE_PREFIX = KeyboardPrefKeys.PREF_BOTTOM_ROW_SCALE_PREFIX;
    public static final String PREF_BOTTOM_PADDING_SCALE_PREFIX = KeyboardPrefKeys.PREF_BOTTOM_PADDING_SCALE_PREFIX;
    public static final String PREF_SIDE_PADDING_SCALE_PREFIX = KeyboardPrefKeys.PREF_SIDE_PADDING_SCALE_PREFIX;
    public static final String PREF_KEY_GAP_SCALE_PREFIX = KeyboardPrefKeys.PREF_KEY_GAP_SCALE_PREFIX;
    public static final String PREF_FLOATING_HEIGHT_PREFIX = KeyboardPrefKeys.PREF_FLOATING_HEIGHT_PREFIX;
    public static final String PREF_FLOATING_WIDTH_PREFIX = KeyboardPrefKeys.PREF_FLOATING_WIDTH_PREFIX;
    public static final String PREF_FLOATING_ENABLED_PREFIX = KeyboardPrefKeys.PREF_FLOATING_ENABLED_PREFIX;
    public static final String PREF_FLOATING_POS_X_PREFIX = KeyboardPrefKeys.PREF_FLOATING_POS_X_PREFIX;
    public static final String PREF_FLOATING_POS_Y_PREFIX = KeyboardPrefKeys.PREF_FLOATING_POS_Y_PREFIX;
    public static final String PREF_FONT_SCALE = KeyboardPrefKeys.PREF_FONT_SCALE;
    public static final String PREF_EMOJI_FONT_SCALE = KeyboardPrefKeys.PREF_EMOJI_FONT_SCALE;
    // SuperApp: clipboard history card scale. <1 shrinks card text AND auto-adds
    // grid columns so more clips fit per line; >1 enlarges text + fewer columns.
    public static final String PREF_CLIPBOARD_FONT_SCALE = KeyboardPrefKeys.PREF_CLIPBOARD_FONT_SCALE;
    public static final String PREF_EMOJI_KEY_FIT = KeyboardPrefKeys.PREF_EMOJI_KEY_FIT;
    public static final String PREF_EMOJI_SKIN_TONE = KeyboardPrefKeys.PREF_EMOJI_SKIN_TONE;
    public static final String PREF_SPACE_HORIZONTAL_SWIPE = KeyboardPrefKeys.PREF_SPACE_HORIZONTAL_SWIPE;
    public static final String PREF_SPACE_VERTICAL_SWIPE = KeyboardPrefKeys.PREF_SPACE_VERTICAL_SWIPE;
    public static final String PREF_DELETE_SWIPE = KeyboardPrefKeys.PREF_DELETE_SWIPE;
    public static final String PREF_AUTOSPACE_AFTER_PUNCTUATION = KeyboardPrefKeys.PREF_AUTOSPACE_AFTER_PUNCTUATION;
    public static final String PREF_AUTOSPACE_AFTER_SUGGESTION = KeyboardPrefKeys.PREF_AUTOSPACE_AFTER_SUGGESTION;
    public static final String PREF_AUTOSPACE_AFTER_GESTURE_TYPING = KeyboardPrefKeys.PREF_AUTOSPACE_AFTER_GESTURE_TYPING;
    public static final String PREF_AUTOSPACE_BEFORE_GESTURE_TYPING = KeyboardPrefKeys.PREF_AUTOSPACE_BEFORE_GESTURE_TYPING;
    public static final String PREF_SHIFT_REMOVES_AUTOSPACE = KeyboardPrefKeys.PREF_SHIFT_REMOVES_AUTOSPACE;
    public static final String PREF_ALWAYS_INCOGNITO_MODE = KeyboardPrefKeys.PREF_ALWAYS_INCOGNITO_MODE;
    public static final String PREF_BIGRAM_PREDICTIONS = KeyboardPrefKeys.PREF_BIGRAM_PREDICTIONS;
    public static final String PREF_SUGGEST_PUNCTUATION = KeyboardPrefKeys.PREF_SUGGEST_PUNCTUATION;
    public static final String PREF_PUNCTUATION_SUGGESTIONS = KeyboardPrefKeys.PREF_PUNCTUATION_SUGGESTIONS;
    public static final String PREF_SUGGEST_CLIPBOARD_CONTENT = KeyboardPrefKeys.PREF_SUGGEST_CLIPBOARD_CONTENT;
    public static final String PREF_GESTURE_INPUT = KeyboardPrefKeys.PREF_GESTURE_INPUT;
    public static final String PREF_VIBRATION_DURATION_SETTINGS = KeyboardPrefKeys.PREF_VIBRATION_DURATION_SETTINGS;
    public static final String PREF_KEYPRESS_SOUND_VOLUME = KeyboardPrefKeys.PREF_KEYPRESS_SOUND_VOLUME;
    public static final String PREF_KEY_LONGPRESS_TIMEOUT = KeyboardPrefKeys.PREF_KEY_LONGPRESS_TIMEOUT;
    public static final String PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY = KeyboardPrefKeys.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY;
    public static final String PREF_GESTURE_PREVIEW_TRAIL = KeyboardPrefKeys.PREF_GESTURE_PREVIEW_TRAIL;
    public static final String PREF_GESTURE_FLOATING_PREVIEW_TEXT = KeyboardPrefKeys.PREF_GESTURE_FLOATING_PREVIEW_TEXT;
    public static final String PREF_GESTURE_FLOATING_PREVIEW_DYNAMIC = KeyboardPrefKeys.PREF_GESTURE_FLOATING_PREVIEW_DYNAMIC;
    public static final String PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM = KeyboardPrefKeys.PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM;
    public static final String PREF_GESTURE_SPACE_AWARE = KeyboardPrefKeys.PREF_GESTURE_SPACE_AWARE;
    public static final String PREF_GESTURE_FAST_TYPING_COOLDOWN = KeyboardPrefKeys.PREF_GESTURE_FAST_TYPING_COOLDOWN;
    public static final String PREF_GESTURE_TRAIL_FADEOUT_DURATION = KeyboardPrefKeys.PREF_GESTURE_TRAIL_FADEOUT_DURATION;
    public static final String PREF_SHOW_SETUP_WIZARD_ICON = KeyboardPrefKeys.PREF_SHOW_SETUP_WIZARD_ICON;
    public static final String PREF_USE_CONTACTS = KeyboardPrefKeys.PREF_USE_CONTACTS;
    public static final String PREF_USE_APPS = KeyboardPrefKeys.PREF_USE_APPS;
    public static final String PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD = KeyboardPrefKeys.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD;

    public static final String PREF_ONE_HANDED_MODE_PREFIX = KeyboardPrefKeys.PREF_ONE_HANDED_MODE_PREFIX;
    public static final String PREF_ONE_HANDED_GRAVITY_PREFIX = KeyboardPrefKeys.PREF_ONE_HANDED_GRAVITY_PREFIX;
    public static final String PREF_ONE_HANDED_SCALE_PREFIX = KeyboardPrefKeys.PREF_ONE_HANDED_SCALE_PREFIX;

    public static final String PREF_SHOW_NUMBER_ROW = KeyboardPrefKeys.PREF_SHOW_NUMBER_ROW;
    public static final String PREF_SHOW_NUMBER_ROW_IN_SYMBOLS = KeyboardPrefKeys.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS;
    public static final String PREF_LOCALIZED_NUMBER_ROW = KeyboardPrefKeys.PREF_LOCALIZED_NUMBER_ROW;
    public static final String PREF_SHOW_NUMBER_ROW_HINTS = KeyboardPrefKeys.PREF_SHOW_NUMBER_ROW_HINTS;
    public static final String PREF_CUSTOM_CURRENCY_KEY = KeyboardPrefKeys.PREF_CUSTOM_CURRENCY_KEY;

    public static final String PREF_SHOW_HINTS = KeyboardPrefKeys.PREF_SHOW_HINTS;
    public static final String PREF_POPUP_KEYS_ORDER = KeyboardPrefKeys.PREF_POPUP_KEYS_ORDER;
    public static final String PREF_POPUP_KEYS_HINT_ORDER = KeyboardPrefKeys.PREF_POPUP_KEYS_HINT_ORDER;
    public static final String PREF_SHOW_POPUP_HINTS = KeyboardPrefKeys.PREF_SHOW_POPUP_HINTS;
    public static final String PREF_MORE_POPUP_KEYS = KeyboardPrefKeys.PREF_MORE_POPUP_KEYS;
    public static final String PREF_SHOW_TLD_POPUP_KEYS = KeyboardPrefKeys.PREF_SHOW_TLD_POPUP_KEYS;

    public static final String PREF_SPACE_TO_CHANGE_LANG = KeyboardPrefKeys.PREF_SPACE_TO_CHANGE_LANG;
    public static final String PREF_LANGUAGE_SWIPE_DISTANCE = KeyboardPrefKeys.PREF_LANGUAGE_SWIPE_DISTANCE;
    public static final String PREF_TOUCHPAD_SENSITIVITY = KeyboardPrefKeys.PREF_TOUCHPAD_SENSITIVITY;
    public static final String PREF_TOUCHPAD_EDGE_SCROLL = KeyboardPrefKeys.PREF_TOUCHPAD_EDGE_SCROLL;

    public static final String PREF_ENABLE_CLIPBOARD_HISTORY = KeyboardPrefKeys.PREF_ENABLE_CLIPBOARD_HISTORY;
    public static final String PREF_CLIPBOARD_HISTORY_RETENTION_TIME = KeyboardPrefKeys.PREF_CLIPBOARD_HISTORY_RETENTION_TIME;
    public static final String PREF_CLIPBOARD_HISTORY_PINNED_FIRST = KeyboardPrefKeys.PREF_CLIPBOARD_HISTORY_PINNED_FIRST;
    public static final String PREF_CLIPBOARD_KEEP_HTML = KeyboardPrefKeys.PREF_CLIPBOARD_KEEP_HTML; // #1813, same key as ClipboardHtml.PREF_KEEP_HTML
    public static final String PREF_CLIPBOARD_USE_FILES = KeyboardPrefKeys.PREF_CLIPBOARD_USE_FILES;
    public static final String PREF_CLIPBOARD_FILES_SIZE_LIMIT = KeyboardPrefKeys.PREF_CLIPBOARD_FILES_SIZE_LIMIT;

    public static final String PREF_ADD_TO_PERSONAL_DICTIONARY = KeyboardPrefKeys.PREF_ADD_TO_PERSONAL_DICTIONARY;
    public static final String PREF_NAVBAR_COLOR = KeyboardPrefKeys.PREF_NAVBAR_COLOR;
    public static final String PREF_ENABLED_SUBTYPES = KeyboardPrefKeys.PREF_ENABLED_SUBTYPES;
    public static final String PREF_SELECTED_SUBTYPE = KeyboardPrefKeys.PREF_SELECTED_SUBTYPE;
    public static final String PREF_URL_DETECTION = KeyboardPrefKeys.PREF_URL_DETECTION;
    public static final String PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG = KeyboardPrefKeys.PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG;
    public static final String PREF_QUICK_PIN_TOOLBAR_KEYS = KeyboardPrefKeys.PREF_QUICK_PIN_TOOLBAR_KEYS;
    // The fixed row next to the suggestions (upstream called it "pinned keys"). The STORED key
    // keeps the old name on purpose — renaming it would silently reset everyone's second row.
    public static final String PREF_SECOND_ROW_TOOLBAR_KEYS = KeyboardPrefKeys.PREF_SECOND_ROW_TOOLBAR_KEYS;
    // Which shipped toolbar arrangement the stored rows are at; see TOOLBAR_LAYOUT_REVISION.
    public static final String PREF_TOOLBAR_LAYOUT_REVISION = KeyboardPrefKeys.PREF_TOOLBAR_LAYOUT_REVISION;
    public static final String PREF_TOOLBAR_KEYS = KeyboardPrefKeys.PREF_TOOLBAR_KEYS;
    public static final String PREF_AUTO_SHOW_TOOLBAR = KeyboardPrefKeys.PREF_AUTO_SHOW_TOOLBAR;
    public static final String PREF_AUTO_HIDE_TOOLBAR = KeyboardPrefKeys.PREF_AUTO_HIDE_TOOLBAR;
    public static final String PREF_CLIPBOARD_TOOLBAR_KEYS = KeyboardPrefKeys.PREF_CLIPBOARD_TOOLBAR_KEYS;
    public static final String PREF_ABC_AFTER_EMOJI = KeyboardPrefKeys.PREF_ABC_AFTER_EMOJI;
    public static final String PREF_ABC_AFTER_CLIP = KeyboardPrefKeys.PREF_ABC_AFTER_CLIP;
    public static final String PREF_ABC_AFTER_SYMBOL_SPACE = KeyboardPrefKeys.PREF_ABC_AFTER_SYMBOL_SPACE;
    public static final String PREF_ABC_AFTER_NUMPAD_SPACE = KeyboardPrefKeys.PREF_ABC_AFTER_NUMPAD_SPACE;
    public static final String PREF_REMOVE_REDUNDANT_POPUPS = KeyboardPrefKeys.PREF_REMOVE_REDUNDANT_POPUPS;
    public static final String PREF_SPACE_BAR_TEXT = KeyboardPrefKeys.PREF_SPACE_BAR_TEXT;
    public static final String PREF_TIMESTAMP_FORMAT = KeyboardPrefKeys.PREF_TIMESTAMP_FORMAT;
    public static final String PREF_TOOLBAR_MODE = KeyboardPrefKeys.PREF_TOOLBAR_MODE;
    public static final String PREF_TOOLBAR_HIDING_GLOBAL = KeyboardPrefKeys.PREF_TOOLBAR_HIDING_GLOBAL;
    public static final String PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE = KeyboardPrefKeys.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE;
    public static final String PREF_SPELLCHECK_SUGGEST = KeyboardPrefKeys.PREF_SPELLCHECK_SUGGEST;
    public static final String PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD = KeyboardPrefKeys.PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD;

    // Emoji
    public static final String PREF_EMOJI_MAX_SDK = KeyboardPrefKeys.PREF_EMOJI_MAX_SDK;
    public static final String PREF_EMOJI_RECENT_KEYS = KeyboardPrefKeys.PREF_EMOJI_RECENT_KEYS;
    // SuperApp addition — pinned emojis grid (5s-hold to pin), mirrors recent keys
    public static final String PREF_EMOJI_PINNED_KEYS = KeyboardPrefKeys.PREF_EMOJI_PINNED_KEYS;
    public static final String PREF_LAST_SHOWN_EMOJI_CATEGORY_ID = KeyboardPrefKeys.PREF_LAST_SHOWN_EMOJI_CATEGORY_ID;
    public static final String PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID = KeyboardPrefKeys.PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID;

    // Grammar check (SuperApp addition — offline GrammarChecker)
    public static final String PREF_GRAMMAR_CHECK_ENABLED = KeyboardPrefKeys.PREF_GRAMMAR_CHECK_ENABLED;
    public static final String PREF_GRAMMAR_FIX_CAPITALIZE_I = KeyboardPrefKeys.PREF_GRAMMAR_FIX_CAPITALIZE_I;
    public static final String PREF_GRAMMAR_FIX_SENTENCE_CAPS = KeyboardPrefKeys.PREF_GRAMMAR_FIX_SENTENCE_CAPS;
    public static final String PREF_GRAMMAR_FIX_REPEATED_WORDS = KeyboardPrefKeys.PREF_GRAMMAR_FIX_REPEATED_WORDS;
    public static final String PREF_GRAMMAR_MODE = KeyboardPrefKeys.PREF_GRAMMAR_MODE; // the ENGINE: "off"|"local"|"remote"|"ai" (label: Grammar engine)
    public static final String PREF_GRAMMAR_CHECK_MODE = KeyboardPrefKeys.PREF_GRAMMAR_CHECK_MODE; // #1077 "auto_correct"|"highlight"|"off", see GrammarMode
    public static final String PREF_DEFAULTS_REVISION = KeyboardPrefKeys.PREF_DEFAULTS_REVISION; // #1077 DefaultsMigration
    public static final String PREF_GRAMMAR_REMOTE_URL = KeyboardPrefKeys.PREF_GRAMMAR_REMOTE_URL;
    public static final String PREF_GRAMMAR_PT_VARIANT = KeyboardPrefKeys.PREF_GRAMMAR_PT_VARIANT; // "pt-PT"|"pt-BR" for a bare "pt" subtype
    public static final String PREF_GRAMMAR_NGRAM_URL = KeyboardPrefKeys.PREF_GRAMMAR_NGRAM_URL; // placeholder for future n-gram API

    // AI Model Routing (SuperApp addition — AiRouter; registry = build.json::keyboard_ai)
    public static final String PREF_AI_PROVIDER = KeyboardPrefKeys.PREF_AI_PROVIDER;        // provider id ("cloud"|"openrouter"|…)
    public static final String PREF_AI_TOKEN_PREFIX = KeyboardPrefKeys.PREF_AI_TOKEN_PREFIX;      // + provider id → that provider's API key
    public static final String PREF_AI_MODEL_PREFIX = KeyboardPrefKeys.PREF_AI_MODEL_PREFIX;      // + provider id → that provider's model id
    public static final String PREF_AI_PRICING_PREFIX = KeyboardPrefKeys.PREF_AI_PRICING_PREFIX;  // + provider id → cached live price catalog (JSON, AiRouter.refreshPricing)
    // Text Enhancements (SuperApp addition — TextEnhancer, ENHANCE toolbar key)
    public static final String PREF_ENHANCE_STYLE = KeyboardPrefKeys.PREF_ENHANCE_STYLE;    // style id from keyboard_ai.styles
    public static final String PREF_ENHANCE_TOOLBAR_KEY = KeyboardPrefKeys.PREF_ENHANCE_TOOLBAR_KEY; // settings-registry key only; state lives in PREF_TOOLBAR_KEYS
    public static final String PREF_ENHANCE_SCOPE = KeyboardPrefKeys.PREF_ENHANCE_SCOPE;    // what the ENHANCE key rewrites: "auto"|"selection"|"field"
    public static final String PREF_ENHANCE_AUTO_PASTE = KeyboardPrefKeys.PREF_ENHANCE_AUTO_PASTE; // a finished rewrite lands in the field without a second tap (#355)
    public static final String PREF_ENHANCE_TONE = KeyboardPrefKeys.PREF_ENHANCE_TONE;      // tone id from keyboard_ai.tones
    public static final String PREF_ENHANCE_LENGTH = KeyboardPrefKeys.PREF_ENHANCE_LENGTH;  // length id from keyboard_ai.lengths
    public static final String PREF_ENHANCE_LANGUAGE = KeyboardPrefKeys.PREF_ENHANCE_LANGUAGE; // language id from keyboard_ai.languages
    public static final String PREF_ENHANCE_TEST = KeyboardPrefKeys.PREF_ENHANCE_TEST;      // settings-registry key only; the try-it box stores nothing
    // "Text Resume" = SUMMARISE (the owner's product name), not a CV and not resuming anything.
    public static final String PREF_SUMMARY_STYLE = KeyboardPrefKeys.PREF_SUMMARY_STYLE;    // summary id from keyboard_ai.summaries
    public static final String PREF_SUMMARY_PROMPT = KeyboardPrefKeys.PREF_SUMMARY_PROMPT;  // settings-registry key only; shows the composed prompt, stores nothing
    public static final String PREF_SUMMARY_TEST = KeyboardPrefKeys.PREF_SUMMARY_TEST;      // settings-registry key only; the try-it box stores nothing
    public static final String PREF_ENHANCE_PROMPT = KeyboardPrefKeys.PREF_ENHANCE_PROMPT;  // settings-registry key only; shows the composed prompt, stores nothing
    // Draft Answer (the Enhance panel's reply mode, ANSWER toolbar key); model = Text Enhancement's
    public static final String PREF_ANSWER_TONE = KeyboardPrefKeys.PREF_ANSWER_TONE;          // tone id from keyboard_ai.tones
    public static final String PREF_ANSWER_LENGTH = KeyboardPrefKeys.PREF_ANSWER_LENGTH;      // length id from keyboard_ai.lengths
    public static final String PREF_ANSWER_LANGUAGE = KeyboardPrefKeys.PREF_ANSWER_LANGUAGE;  // language id from keyboard_ai.languages
    public static final String PREF_ANSWER_TOOLBAR_KEY = KeyboardPrefKeys.PREF_ANSWER_TOOLBAR_KEY; // settings-registry key only; state lives in PREF_TOOLBAR_KEYS
    public static final String PREF_ANSWER_PROMPT = KeyboardPrefKeys.PREF_ANSWER_PROMPT;      // settings-registry key only; shows the composed prompt
    public static final String PREF_ANSWER_MODEL = KeyboardPrefKeys.PREF_ANSWER_MODEL; // settings-registry key only; read-only model line
    public static final String PREF_AI_PREAMBLE = KeyboardPrefKeys.PREF_AI_PREAMBLE;        // settings-registry key only; shows the shared preambles, stores nothing

    public static final String PREF_VERSION_CODE = KeyboardPrefKeys.PREF_VERSION_CODE;
    public static final String PREF_LIBRARY_CHECKSUM = KeyboardPrefKeys.PREF_LIBRARY_CHECKSUM;
    public static final String PREF_SAVE_SUBTYPE_PER_APP = KeyboardPrefKeys.PREF_SAVE_SUBTYPE_PER_APP;
    public static final String PREF_SAVED_APP_SUBTYPE_PREFIX = KeyboardPrefKeys.PREF_SAVED_APP_SUBTYPE_PREFIX;

    private Context mContext;
    private SharedPreferences mPrefs;
    private SettingsValues mSettingsValues;
    private final ReentrantLock mSettingsValuesLock = new ReentrantLock();

    // static cache for background images to avoid potentially slow reload on every settings reload
    private final static Drawable[] sCachedBackgroundImages = new Drawable[4];

    private static final Settings sInstance = new Settings();

    // preferences that are not used in SettingsValues and thus should not trigger reload when changed
    private static boolean reloadOnChanged(String key) {
        return switch (key) {
            case PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID, PREF_LAST_SHOWN_EMOJI_CATEGORY_ID, PREF_EMOJI_RECENT_KEYS,
                 PREF_EMOJI_PINNED_KEYS, PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG, PREF_SELECTED_SUBTYPE -> false;
            default -> !key.startsWith(PREF_SAVED_APP_SUBTYPE_PREFIX) && !key.startsWith("floating_pos");
        };
    }

    public static Settings getInstance() {
        return sInstance;
    }

    public static SettingsValues getValues() {
        return sInstance.mSettingsValues;
    }

    public static Context getCurrentContext() {
        return sInstance.mContext;
    }

    public static void init(final Context context) {
        sInstance.onCreate(context);
    }

    private Settings() {
        // Intentional empty constructor for singleton.
    }

    private void onCreate(final Context context) {
        mContext = context;
        mPrefs = KtxKt.prefs(context);
        mPrefs.registerOnSharedPreferenceChangeListener(this);
    }

    public void onDestroy() {
        mPrefs.unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onSharedPreferenceChanged(final SharedPreferences prefs, final String key) {
        if (key != null && !reloadOnChanged(key))
            return;
        mSettingsValuesLock.lock();
        try {
            if (mSettingsValues == null) {
                // TODO: Introduce a static function to register this class and ensure that
                // loadSettings must be called before "onSharedPreferenceChanged" is called.
                Log.w(TAG, "onSharedPreferenceChanged called before loadSettings.");
                return;
            }
            ToolbarUtilsKt.clearCustomToolbarKeyCodes();
            loadSettings(mContext, mSettingsValues.mLocale, mSettingsValues.mInputAttributes);
            StatsUtils.onLoadSettings(mSettingsValues);
        } finally {
            mSettingsValuesLock.unlock();
        }
        if (PREF_ADDITIONAL_SUBTYPES.equals(key)) {
            SubtypeSettings.INSTANCE.reloadEnabledSubtypes(mContext);
        }
    }

    /** convenience function for the rare situations where we need to load settings but may not have a keyboard */
    public void loadSettings(final Context context) {
        if (mSettingsValues != null) return;
        final Locale locale = ConfigurationCompatKt.locale(context.getResources().getConfiguration());
        final InputAttributes inputAttributes = new InputAttributes(new EditorInfo(), false, context.getPackageName());
        loadSettings(context, locale, inputAttributes);
    }

    public void loadSettings(final Context context, final Locale locale,
                             @NonNull final InputAttributes inputAttributes) {
        mSettingsValuesLock.lock();
        mContext = context;
        try {
            final SharedPreferences prefs = mPrefs;
            Log.i(TAG, "loadSettings");
            mSettingsValues = RunInLocaleKt.runInLocale(context, locale,
                    ctx -> new SettingsValues(ctx, prefs, ctx.getResources(), inputAttributes));
        } finally {
            mSettingsValuesLock.unlock();
        }
    }

    public void stopListener() {
        mPrefs.unregisterOnSharedPreferenceChangeListener(this);
    }

    public void startListener() {
        mPrefs.registerOnSharedPreferenceChangeListener(this);
    }

    // TODO: Remove this method and add proxy method to SettingsValues.
    public SettingsValues getCurrent() {
        return mSettingsValues;
    }

    public static int readScreenMetrics(final Resources res) {
        return res.getInteger(R.integer.config_screen_metrics);
    }

    public static boolean readVibrationEnabled(final SharedPreferences prefs) {
        return prefs.getBoolean(PREF_VIBRATE_ON, Defaults.PREF_VIBRATE_ON)
                && AudioAndHapticFeedbackManager.getInstance().hasVibrator();
    }

    public void toggleAutoCorrect() {
        // #1077: the mode is the one switch; the old key code flips between Auto Correct and Highlight.
        GrammarMode.write(mPrefs, GrammarMode.read(mPrefs) == GrammarMode.AUTO_CORRECT ? GrammarMode.HIGHLIGHT : GrammarMode.AUTO_CORRECT);
    }

    /** #1077: the toolbar's Grammar mode icon: Auto Correct -> Highlight -> Off -> Auto Correct (#1103). */
    public void cycleGrammarMode() {
        GrammarMode.write(mPrefs, GrammarMode.read(mPrefs).next());
    }

    public static boolean readGestureDynamicPreviewEnabled(final SharedPreferences prefs) {
        final boolean followSystem = prefs.getBoolean(PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM, Defaults.PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM);
        final boolean defValue = Defaults.PREF_GESTURE_DYNAMIC_PREVIEW_FOLLOW_SYSTEM;
        final boolean curValue = prefs.getBoolean(Settings.PREF_GESTURE_FLOATING_PREVIEW_DYNAMIC, defValue);
        return followSystem ? defValue : curValue;
    }

    public static boolean readGestureDynamicPreviewDefault(final Context context) {
        // if transitions are disabled for the system (reduced motion), moving preview should be disabled
        return SettingsKt.getTransitionAnimationScale(context) != 0.0f;
    }

    public static int readDefaultGestureFastTypingCooldown(final Resources res) {
        return res.getInteger(R.integer.config_gesture_static_time_threshold_after_fast_typing);
    }

    public void toggleAlwaysIncognitoMode() {
        final boolean oldValue = mPrefs.getBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, Defaults.PREF_ALWAYS_INCOGNITO_MODE);
        mPrefs.edit().putBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, !oldValue).apply();
    }

    public static ToolbarMode readToolbarMode(final SharedPreferences prefs) {
        return ToolbarMode.valueOf(prefs.getString(PREF_TOOLBAR_MODE, Defaults.PREF_TOOLBAR_MODE));
    }

    public static KeyboardActionListener.SwipeAction readHorizontalSpaceSwipe(SharedPreferences prefs) {
        try {
            String value = prefs.getString(PREF_SPACE_HORIZONTAL_SWIPE, Defaults.PREF_SPACE_HORIZONTAL_SWIPE);
            return KeyboardActionListener.SwipeAction.valueOf(value);
        } catch (IllegalArgumentException e) {
            return KeyboardActionListener.SwipeAction.NONE;
        }
    }

    public static KeyboardActionListener.SwipeAction readVerticalSpaceSwipe(SharedPreferences prefs) {
        try {
            String value = prefs.getString(PREF_SPACE_VERTICAL_SWIPE, Defaults.PREF_SPACE_VERTICAL_SWIPE);
            return KeyboardActionListener.SwipeAction.valueOf(value);
        } catch (IllegalArgumentException e) {
            return KeyboardActionListener.SwipeAction.NONE;
        }
    }

    public static boolean readFullscreenModeAllowed(final Resources res) {
        return res.getBoolean(R.bool.config_fullscreen_mode_allowed);
    }

    public static boolean readShowSetupWizardIcon(final SharedPreferences prefs,
                                                  final Context context) {
        if (!prefs.contains(PREF_SHOW_SETUP_WIZARD_ICON)) {
            final ApplicationInfo appInfo = context.getApplicationInfo();
            final boolean isApplicationInSystemImage =
                    (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            // Default value
            return !isApplicationInSystemImage;
        }
        return prefs.getBoolean(PREF_SHOW_SETUP_WIZARD_ICON, Defaults.PREF_SHOW_SETUP_WIZARD_ICON);
    }

    public static boolean readOneHandedModeEnabled(SharedPreferences prefs, boolean landscape, boolean split, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, split, folded);
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_MODE_PREFIX, index, 3);
        return prefs.getBoolean(key, Defaults.PREF_ONE_HANDED_MODE);
    }

    public void writeOneHandedModeEnabled(final boolean enabled) {
        final boolean landscape = mSettingsValues.mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE;
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, mSettingsValues.mIsSplitKeyboardEnabled, FoldableUtils.INSTANCE.isFolded());
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_MODE_PREFIX, index, 3);
        mPrefs.edit().putBoolean(key, enabled).apply();
    }

    public static float readOneHandedModeScale(SharedPreferences prefs, boolean landscape, boolean split, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, split, folded);
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_SCALE_PREFIX, index, 3);
        return prefs.getFloat(key, Defaults.PREF_ONE_HANDED_SCALE);
    }

    public void writeOneHandedModeScale(final Float scale) {
        final boolean landscape = mSettingsValues.mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE;
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, mSettingsValues.mIsSplitKeyboardEnabled, FoldableUtils.INSTANCE.isFolded());
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_SCALE_PREFIX, index, 3);
        mPrefs.edit().putFloat(key, scale).apply();
    }

    public static int readOneHandedModeGravity(SharedPreferences prefs, boolean landscape, boolean split, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, split, folded);
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_GRAVITY_PREFIX, index, 3);
        return prefs.getInt(key, Defaults.PREF_ONE_HANDED_GRAVITY);
    }

    public void writeOneHandedModeGravity(final int gravity) {
        final boolean landscape = mSettingsValues.mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE;
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, mSettingsValues.mIsSplitKeyboardEnabled, FoldableUtils.INSTANCE.isFolded());
        String key = SettingsKt.createPrefKeyForBooleanSettings(PREF_ONE_HANDED_GRAVITY_PREFIX, index, 3);
        mPrefs.edit().putInt(key, gravity).apply();
    }

    public void writeSplitKeyboardEnabled(boolean enabled, boolean isLandscape, boolean isFolded) {
        String pref = isLandscape
                        ? (isFolded ? PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE : PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE)
                        : (isFolded ? PREF_ENABLE_SPLIT_KEYBOARD_FOLDED : PREF_ENABLE_SPLIT_KEYBOARD);
        mPrefs.edit().putBoolean(pref, enabled).apply();
    }

    public static boolean readSplitKeyboardEnabled(SharedPreferences prefs, boolean isLandscape, boolean isFolded) {
        String pref = isLandscape
                      ? (isFolded ? PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE : PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE)
                      : (isFolded ? PREF_ENABLE_SPLIT_KEYBOARD_FOLDED : PREF_ENABLE_SPLIT_KEYBOARD);
        return prefs.getBoolean(pref, Defaults.PREF_ENABLE_SPLIT_KEYBOARD);
    }

    public static float readSplitSpacerScale(SharedPreferences prefs, boolean landscape, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, folded);
        final Float[] defaults = Defaults.PREF_SPLIT_SPACER_SCALE;
        final float defaultValue = defaults[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_SPLIT_SPACER_SCALE_PREFIX, index, 2), defaultValue);
    }

    public static float readBottomPaddingScale(SharedPreferences prefs, boolean landscape, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, folded);
        final Float[] defaults = Defaults.PREF_BOTTOM_PADDING_SCALE;
        final float defaultValue = defaults[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_BOTTOM_PADDING_SCALE_PREFIX, index, 2), defaultValue);
    }

    public static float readSidePaddingScale(SharedPreferences prefs, boolean landscape, boolean split, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, split, folded);
        final Float[] defaults = Defaults.PREF_SIDE_PADDING_SCALE;
        final float defaultValue = defaults[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_SIDE_PADDING_SCALE_PREFIX, index, 3), defaultValue);
    }

    public static float readHeightScale(SharedPreferences prefs, boolean landscape, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, folded);
        final Float[] defaults = Defaults.PREF_KEYBOARD_HEIGHT_SCALE;
        final float defaultValue = defaults[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, index, 2), defaultValue);
    }

    public static float readBottomRowScale(SharedPreferences prefs, boolean landscape, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, folded);
        final Float[] defaults = Defaults.PREF_BOTTOM_ROW_SCALE;
        final float defaultValue = defaults[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_BOTTOM_ROW_SCALE_PREFIX, index, 2), defaultValue);
    }

    public static float readKeyGapScale(SharedPreferences prefs, boolean landscape, boolean folded) {
        int index = SettingsKt.findIndexOfDefaultSetting(landscape, folded);
        float defaultValue = Defaults.PREF_KEY_GAP_SCALE[index];
        return prefs.getFloat(SettingsKt.createPrefKeyForBooleanSettings(PREF_KEY_GAP_SCALE_PREFIX, index, 2), defaultValue);
    }

    public static boolean readHasHardwareKeyboard(final Configuration conf) {
        // The standard way of finding out whether we have a hardware keyboard. This code is taken
        // from InputMethodService#onEvaluateInputShown, which canonically determines this.
        // In a nutshell, we have a keyboard if the configuration says the type of hardware keyboard
        // is NOKEYS and if it's not hidden (e.g. folded inside the device).
        return conf.keyboard != Configuration.KEYBOARD_NOKEYS
                && conf.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES;
    }

    public boolean readShowToolbarOnly() {
        return mSettingsValues.mHasHardwareKeyboard
            && mPrefs.getBoolean(PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD, Defaults.PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD);
    }

    @Nullable public static Drawable readUserBackgroundImage(final Context context, final boolean night) {
        final boolean landscape = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        final int index = (night ? 1 : 0) + (landscape ? 2 : 0);
        if (sCachedBackgroundImages[index] != null) return sCachedBackgroundImages[index];

        File image = getCustomBackgroundFile(context, night, landscape);
        if (!image.isFile() && landscape)
            image = getCustomBackgroundFile(context, night, false); // fall back to portrait image for historic reasons
        if (!image.isFile()) return null;
        try {
            sCachedBackgroundImages[index] = new BitmapDrawable(context.getResources(), BitmapFactory.decodeFile(image.getAbsolutePath()));
            return sCachedBackgroundImages[index];
        } catch (Exception e) {
            return null;
        }
    }

    public static File getCustomBackgroundFile(final Context context, final boolean night, final boolean landscape) {
        return new File(DeviceProtectedUtils.getFilesDir(context), "custom_background_image" + (landscape ? "_landscape" : "") + (night ? "_night" : ""));
    }

    public static void clearCachedBackgroundImages() {
        Arrays.fill(sCachedBackgroundImages, null);
    }

    public static Context getDayNightContext(final Context context, final boolean wantNight) {
        final boolean isNight = ResourceUtils.isNight(context.getResources());
        if (isNight == wantNight)
            return context;
        final Configuration config = new Configuration(context.getResources().getConfiguration());
        final int night = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        final int uiModeWithNightBitsZero = config.uiMode - night;
        config.uiMode = uiModeWithNightBitsZero + (wantNight ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        final ContextThemeWrapper wrapper = new ContextThemeWrapper(context, R.style.platformActivityTheme);
        wrapper.applyOverrideConfiguration(config);
        return wrapper;
    }

    public boolean isTablet() {
        return mContext.getResources().getInteger(R.integer.config_screen_metrics) >= 3;
    }

    @SuppressLint("DiscouragedApi")
    public int getStringResIdByName(final String name) {
        return mContext.getResources().getIdentifier(name, "string", mContext.getPackageName());
    }

    public String getInLocale(@StringRes final int resId, final Locale locale) {
        return RunInLocaleKt.runInLocale(mContext, locale, (ctx) -> ctx.getString(resId));
    }

    public String readCustomCurrencyKey() {
        return mPrefs.getString(PREF_CUSTOM_CURRENCY_KEY, Defaults.PREF_CUSTOM_CURRENCY_KEY);
    }

    public Integer getCustomToolbarKeyCode(ToolbarKey key) {
        return ToolbarUtilsKt.getCustomKeyCode(key, mPrefs);
    }

    public Integer getCustomToolbarLongpressCode(ToolbarKey key) {
        return ToolbarUtilsKt.getCustomLongpressKeyCode(key, mPrefs);
    }

    public static File getCustomFontFile(final Context context) {
        return new File(DeviceProtectedUtils.getFilesDir(context), "custom_font");
    }

    public static File getCustomEmojiFontFile(final Context context) {
        return new File(DeviceProtectedUtils.getFilesDir(context), "custom_emoji_font");
    }

    // "default" layout as in this is used if nothing else is specified in the subtype
    public static String readDefaultLayoutName(final LayoutType type, final SharedPreferences prefs) {
        return prefs.getString(PREF_LAYOUT_PREFIX + type.name(), Defaults.INSTANCE.getDefault(type));
    }

    public static void writeDefaultLayoutName(@Nullable final String name, final LayoutType type, final SharedPreferences prefs) {
        if (name == null) prefs.edit().remove(PREF_LAYOUT_PREFIX + type.name()).apply();
        else prefs.edit().putString(PREF_LAYOUT_PREFIX + type.name(), name).apply();
    }

    public void saveSubtypeForApp(RichInputMethodSubtype subtype, String packageName) {
        if (isSubtypePerApp() && ! StringUtils.isEmpty(packageName)) {
            mPrefs.edit().putString(PREF_SAVED_APP_SUBTYPE_PREFIX + packageName,
                                    SettingsSubtype.Companion.toSettingsSubtype(subtype.getRawSubtype()).toPref()).apply();
        }
    }

    public RichInputMethodSubtype getSubtypeForApp(String packageName) {
        if (! isSubtypePerApp() || StringUtils.isEmpty(packageName)) return null;
        var subtypePref = mPrefs.getString(PREF_SAVED_APP_SUBTYPE_PREFIX + packageName, null);
        if (subtypePref == null) return null;
        var settingsSubtype = SettingsSubtype.Companion.toSettingsSubtype(subtypePref);
        var subtype = settingsSubtype.toEnabledSubtype();
        if (subtype == null) subtype = RichInputMethodManager.getInstance().findSubtypeForHintLocale(settingsSubtype.getLocale());
        return subtype != null? RichInputMethodSubtype.Companion.get(subtype) : null;
    }

    private boolean isSubtypePerApp() {
        return mPrefs.getBoolean(PREF_SAVE_SUBTYPE_PER_APP, Defaults.PREF_SAVE_SUBTYPE_PER_APP);
    }

    public static PunctuationSuggestions readPunctuationSuggestions(Context context) {
        SharedPreferences prefs = KtxKt.prefs(context);
        String[] suggestPuncsSpec = prefs.contains(PREF_PUNCTUATION_SUGGESTIONS)
            ? prefs.getString(PREF_PUNCTUATION_SUGGESTIONS, "").split("\\s+")
            : PopupKeySpec.splitKeySpecs(context.getString(R.string.suggested_punctuations));
        return PunctuationSuggestions.newPunctuationSuggestions(suggestPuncsSpec);
    }
}
