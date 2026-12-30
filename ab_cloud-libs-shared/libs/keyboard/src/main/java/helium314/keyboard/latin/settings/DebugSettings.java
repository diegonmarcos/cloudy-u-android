/*
 * Copyright (C) 2010 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin.settings;

import helium314.keyboard.settings.store.KeyboardPrefKeys;

/**
 * Debug settings for the application.
 */
public final class DebugSettings {
    public static final String PREF_DEBUG_MODE = KeyboardPrefKeys.PREF_DEBUG_MODE;
    public static final String PREF_FORCE_NON_DISTINCT_MULTITOUCH = KeyboardPrefKeys.PREF_FORCE_NON_DISTINCT_MULTITOUCH;
    public static final String PREF_SLIDING_KEY_INPUT_PREVIEW = KeyboardPrefKeys.PREF_SLIDING_KEY_INPUT_PREVIEW;
    public static final String PREF_SHOW_DEBUG_SETTINGS = KeyboardPrefKeys.PREF_SHOW_DEBUG_SETTINGS;
    public static final String PREF_KEY_DUMP_DICT_PREFIX = KeyboardPrefKeys.PREF_KEY_DUMP_DICT_PREFIX;

    public static final String PREF_SHOW_SUGGESTION_INFOS = KeyboardPrefKeys.PREF_SHOW_SUGGESTION_INFOS;
    private DebugSettings() {
        // This class is not publicly instantiable.
    }
}
