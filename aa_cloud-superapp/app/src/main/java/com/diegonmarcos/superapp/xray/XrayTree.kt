package com.diegonmarcos.superapp.xray

/**
 * #1504 The declared X-Ray tree: the Watchtower - Obsv pages of build.json section `config` plus the four relocated to Setup ▸ Launcher
 * (Perms, Logcat, X-Ray App, Remote Control, About), in declaration order (a unit test keeps this list equal to the declaration). Each page maps to where the export covers it: the walked X-Ray sections, or the group of probes that stands for it.
 */
object XrayTree {
    const val WALKED = "X-Ray (walked page)"

    val PAGES = listOf("perms", "logcat", "xray-app", "remote-control", "app-about", "xray", "logcat-fleet", "battery", "data-usage")

    /** page id → how the export covers it. */
    val COVERAGE: Map<String, String> = mapOf(
        "xray" to WALKED,
        "xray-app" to "$WALKED: the app-scoped groups (Engine Profiles, App & Build, Repo & Releases, app Resources, SuperApp agents)",
        "logcat-fleet" to XrayProbes.G_LOGCAT,
        // #2301 the permission probes (accessibility, adb) stand for what Remote Control can use
        "remote-control" to XrayProbes.G_PERMS,
        "app-about" to "$WALKED: the App & Build and Repo & Releases groups",
        "logcat" to XrayProbes.G_LOGCAT,
        "perms" to XrayProbes.G_PERMS,
        "battery" to XrayProbes.G_BATTERY,
        // #2032 X-Ray Device > Data usage: the network tracker's usage probes stand for it
        "data-usage" to XrayProbes.G_NETWORK,
    )

    fun manifest(pages: List<String>, walked: Boolean): List<XSection> = listOf(
        XSection("Report", "Pages and groups walked", SRC_APP,
            pages.joinToString("\n") { "config/$it -> ${COVERAGE[it] ?: "NOT COVERED"}" } +
                if (walked) "" else "\n(the X-Ray page was not available to walk)"),
    )
}
