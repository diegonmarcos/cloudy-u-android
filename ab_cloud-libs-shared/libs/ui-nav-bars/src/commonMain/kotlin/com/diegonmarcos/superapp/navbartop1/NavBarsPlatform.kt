package com.diegonmarcos.superapp.navbartop1

/**
 * #2207 THE PLATFORM SEAM OF THE SHARED NAV BARS. Like libs/bottomnav's NavPlatform.kt: the functions are declared by NAME here (the contract) and DEFINED once per
 * platform in the one source tree that platform compiles:
 *
 *   Android  libs/ui-nav-bars/src/main/.../navbartop1/NavBarsPlatformAndroid.kt
 *   Wasm     ab_cloud-libs-shared/web/fleet-ui/src/wasmJsMain/.../navbartop1/NavBarsPlatformWasm.kt
 *
 *   internal fun platformCurrentNavUi(): NavUiSettings                      @Composable  the settings in force (Android: the persisted prefs over the app default)
 *   internal fun platformChromeBarVisibility(hidden, content)              @Composable  slides a bar away while the chrome is hidden
 *   internal fun Modifier.platformTestTagsAsResourceId(): Modifier         test tags as resource ids (Android UI tests; nothing on the web)
 *   internal fun platformWindowHeightPx(): () -> Int                       @Composable  the window's height, read on each layout
 */
internal object NavBarsPlatform

/** #2461 Where a Configs strip remembers its last parent and each parent's last page: platformConfigsMemory(), one per platform. */
internal interface ConfigsMemory {
    fun get(key: String): String?
    fun put(key: String, value: String)
}
