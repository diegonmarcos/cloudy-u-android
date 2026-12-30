package com.diegonmarcos.cgomniverse

internal actual fun platformBaked(): Baked = Baked(
    BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION, BuildConfig.UI_STACKS_B64, BuildConfig.UI_TARGETS_B64,
    BuildConfig.STORE_B64, BuildConfig.AVATAR_B64, BuildConfig.GALAXY_TABS, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHORT_SHA,
)
