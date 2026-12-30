package com.diegonmarcos.cgomniverse

/** What the build bakes from the declarations (build.json, data/store.json, data/avatar.json), the version included. */
internal data class Baked(
    val uiSectionsB64: String,
    val uiBottomNav: String,
    val uiDefaultSection: String,
    val uiStacksB64: String,
    val uiTargetsB64: String,
    val storeB64: String,
    val avatarB64: String,
    val galaxyTabs: String,
    val versionName: String,
    val gitShortSha: String,
)

/** The APK's BuildConfig fields, the page's document bundle. */
internal expect fun platformBaked(): Baked
