package com.diegonmarcos.hardtechcad

/** What the build bakes from the declarations (build.json), the version included. */
internal data class Baked(
    val uiSectionsB64: String,
    val uiBottomNav: String,
    val uiDefaultSection: String,
    val uiStacksB64: String,
    val uiTargetsB64: String,
    val uiLibrariesB64: String,
    val modelsBase: String,
    val versionName: String,
    val versionCode: Int,
    val gitShortSha: String,
)

/** The APK's BuildConfig fields, the page's document bundle. */
internal expect fun platformBaked(): Baked
