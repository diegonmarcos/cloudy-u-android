package com.diegonmarcos.cgomniverse

import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The declarations app/build.gradle bakes, decoded once. [nav] is libs:bottomnav's NavDecl (build.json::ui bottom_nav, sections,
 * default_section): the bottom bar, the title and the first row all come from it, Kotlin names no section label. [stacks] is
 * ui.stacks (the kind each section's page draws) and [targets] the declared sources entries name. [worlds] is data/store.json (the
 * Store's catalogue, generated from data/fwa.md) and [avatar] data/avatar.json (the configurator's groups and default avatar).
 */
object Decl {
    private val baked by lazy { platformBaked() }

    val nav: NavDecl by lazy {
        NavDecl.fromBuildConfig(baked.uiSectionsB64, baked.uiBottomNav, baked.uiDefaultSection)
    }

    val stacks: String by lazy { decode(baked.uiStacksB64) }
    val targets: String by lazy { decode(baked.uiTargetsB64) }
    val worlds: List<World> by lazy { Store.parse(decode(baked.storeB64)) }
    /** data/avatar.json as text; its decoder is the platform's (Avatar.kt). */
    val avatarJson: String by lazy { decode(baked.avatarB64) }

    /** #1711 Galaxy's declared default tabs (build.json::galaxy_tabs): Store ids, in tab order. */
    val galaxyTabs: List<String> by lazy { Tabs.ids(baked.galaxyTabs) }

    /** The one section Kotlin dispatches on: the gear on the first row opens it (declared in ui.sections, not on the bottom bar). */
    const val SECTION_ABOUT = "about"
    /** Where "Open in Galaxy" lands. */
    const val SECTION_GALAXY = "galaxy"
    /** Where Galaxy's "+" lands: the Store is the world picker. */
    const val SECTION_STORE = "store"

    @OptIn(ExperimentalEncodingApi::class)
    private fun decode(b64: String): String = Base64.decode(b64).decodeToString()
}
