package com.diegonmarcos.cloudc3.pages

/* #2207 stage B: moved out of InfraPages.kt unchanged (that file is Android-bound); shared with the wasm page. */

/** The Infra screen ids: build.json::ui.sections[infra].pages, plus [PROJECTS], which Projects > Docs > Table draws (#2250). */
object InfraSections {
    const val PROVIDERS = "providers"
    const val MACHINES = "machines"
    const val SERVERLESS = "serverless"
    const val NODE_PYTHON = "node_python"
    const val STORAGE = "storage"
    const val DESKTOP = "desktop"
    const val MOBILE = "mobile"
    const val GADGETS = "gadgets"
    const val DOMAINS = "domains"
    const val DOMAINS_PUBLIC = "domains_public"
    const val PROJECTS = "projects"
    val ALL = listOf(PROVIDERS, MACHINES, SERVERLESS, NODE_PYTHON, STORAGE, DESKTOP, MOBILE, GADGETS, DOMAINS, DOMAINS_PUBLIC, PROJECTS)
}

/** Test tags of the Infra pages, for the declaration-to-screen suite. */
object InfraTags {
    fun screen(section: String) = "infra_screen_$section"
    fun row(section: String, id: String) = "infra_row_${section}_$id"
    fun head(section: String, id: String) = "infra_head_${section}_$id"
    const val LIVE_NOTE = "infra_live_note"
    const val IDENTITIES_NOTE = "infra_identities_note"
    const val IDENTITIES_TOKEN = "infra_identities_token"
}
