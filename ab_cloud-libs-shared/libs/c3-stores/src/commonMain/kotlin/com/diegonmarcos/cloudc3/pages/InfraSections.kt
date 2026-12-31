package com.diegonmarcos.cloudc3.pages

/* #2207 stage B: moved out of InfraPages.kt unchanged (that file is Android-bound); shared with the wasm page. */

/** The Infra screen ids: build.json::ui.sections[infra].pages, plus [PROJECTS], which Projects > Docs > Table draws (#2250). */
object InfraSections {
    const val PROVIDERS = "providers"
    const val PROVIDERS_SELF = "providers_self"
    const val MACHINES = "machines"
    const val SERVERLESS = "serverless"
    const val NODE_PYTHON = "node_python"
    const val STORAGE = "storage"
    const val ST_NAS = "st_nas"
    const val ST_DRIVES = "st_drives"
    const val ST_KERNEL = "st_kernel"
    const val ST_VOLUMES = "st_volumes"
    const val ST_ENDPOINTS = "st_endpoints"
    const val DESKTOP = "desktop"
    const val MOBILE = "mobile"
    const val GADGETS = "gadgets"
    const val DOMAINS = "domains"
    const val DOMAINS_PUBLIC = "domains_public"
    const val PROJECTS = "projects"
    val ALL = listOf(PROVIDERS, DOMAINS, DOMAINS_PUBLIC, PROVIDERS_SELF, DESKTOP, MOBILE, GADGETS, MACHINES, SERVERLESS, NODE_PYTHON, STORAGE, ST_NAS, ST_DRIVES, ST_KERNEL, ST_VOLUMES, ST_ENDPOINTS, PROJECTS)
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
