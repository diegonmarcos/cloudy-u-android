package com.diegonmarcos.hardtechcad

internal actual fun platformBaked(): Baked = Baked(
    BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION, BuildConfig.UI_STACKS_B64, BuildConfig.UI_TARGETS_B64,
    BuildConfig.UI_LIBRARIES_B64, BuildConfig.MODELS_BASE, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.GIT_SHORT_SHA,
)
