package com.diegonmarcos.cloudcalc

/** The APK's [Declarations] source: the blobs app/build.gradle bakes from build.json::ui. The web twin is src/wasmJsMain. */
internal fun platformDeclSource(): DeclSource = DeclSource(
    declText(BuildConfig.UI_SECTIONS_B64), BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION, BuildConfig.UI_TILE_COLUMNS,
    declText(BuildConfig.UI_MODES_B64),
)
