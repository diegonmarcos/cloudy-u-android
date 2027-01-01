package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The navigation declaration app/build.gradle bakes from build.json::ui (bottom_nav, sections, default_section),
 * decoded once through libs:bottomnav's NavDecl. Kotlin names no section label: the bottom nav, the second
 * row and the title dropdown all come from it. The SI section's page and Context's CGCs child page (six groups, two
 * rows) are the personas of assets/si/personas.json: their ids are data, declared in build.json::ui too
 * (test-superintel-app.sh and PersonasTest hold the two in step), so Kotlin names none of them.
 */
object Decl {
    val nav: NavDecl by lazy {
        NavDecl.fromBuildConfig(bakedSectionsB64, bakedBottomNav, bakedDefaultSection)
    }

    /** #2083 the CGCs page of Context, rebuilt as the two-row section it was (the six groups); null when not declared. */
    @OptIn(ExperimentalEncodingApi::class)
    val cgcs: com.diegonmarcos.superapp.bottomnav.NavSection? by lazy {
        runCatching { CgcLayout.section(Base64.Default.decode(bakedSectionsB64).decodeToString()) }.getOrNull()
    }

    /** #2503 Topics > Notebook keeps its own strip (Notebooks, Sources, Chat, Studio): the page's children, as a section keyed by the page id. */
    val notebook: com.diegonmarcos.superapp.bottomnav.NavSection? by lazy {
        nav.section(SECTION_TOPICS)?.page(PAGE_NOTEBOOK)?.let { com.diegonmarcos.superapp.bottomnav.NavSection(it.id, it.label, it.icon, it.pages) }
    }

    /** The ids Kotlin dispatches on; test-superintel-app.sh diffs them against build.json::ui in both directions. */
    const val SECTION_SI = "si"
    const val SECTION_TOPICS = "topics"
    const val SECTION_CONTEXT = "context"
    const val SECTION_CONFIGS = "configs"
    const val SECTION_MODELS = "models"
    const val SECTION_CODE = "code"
    const val SECTION_TOOLS = "cloudtools"
    const val PAGE_TOPICS = "topics"
    const val PAGE_TELEGRAM = "telegram"
    const val PAGE_NOTEBOOK = "notebook"
    const val PAGE_ROUTER = "router"
    const val PAGE_GENERAL = "general"
    const val PAGE_PERMS = "perms"
    const val PAGE_NB_NOTEBOOKS = "nb_notebooks"
    const val PAGE_NB_SOURCES = "nb_sources"
    const val PAGE_NB_CHAT = "nb_chat"
    const val PAGE_NB_STUDIO = "nb_studio"
    const val PAGE_TOOLS_MODELS = "tools_models"
    const val PAGE_TOOLS_PICKERS = "tools_pickers"
    const val PAGE_TOOLS_TASKS = "tools_tasks"
    const val PAGE_SPECIALISTS_LITE = "specialists_lite"
    const val PAGE_SPECIALISTS_TINY = "specialists_tiny"
    const val PAGE_MODELS = "models"
    const val PAGE_BACKEND = "backend"
    const val PAGE_ABOUT = "about"
}
