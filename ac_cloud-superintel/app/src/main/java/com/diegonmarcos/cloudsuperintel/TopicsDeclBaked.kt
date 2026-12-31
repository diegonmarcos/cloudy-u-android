package com.diegonmarcos.cloudsuperintel

private val bakedDecl: TopicsDecl by lazy {
    runCatching { TopicsDecl.fromSections(String(java.util.Base64.getDecoder().decode(BuildConfig.UI_SECTIONS_B64))) }.getOrDefault(TopicsDecl.EMPTY)
}

/** The declaration baked into the APK. */
val TopicsDecl.Companion.baked: TopicsDecl get() = bakedDecl
