package com.diegonmarcos.cloudsearch.ui


/**
 * #797 the icon VOCABULARY a declaration may name (a vertical's, an engine's or a calculator's
 * `icon`), each a Phosphor icon as the mockup draws it (app/tools/phosphor.json, generated into
 * res/drawable/ph_*). test/test-search-shell.sh holds every declared icon to a branch here, so a
 * misspelt name fails the build instead of drawing [fallback].
 */
object IconCatalog {
    val fallback: String = "ph_package"

    /** The island's icon while Saved Items is showing (not a declared name). */
    const val SAVED = "saved"

    fun res(name: String): String = when (name) {
        "house" -> "ph_house"
        "jobs" -> "ph_briefcase"
        "assistant" -> "ph_shooting_star"
        "groceries" -> "ph_shopping_cart"
        "things" -> "ph_package"
        "globe" -> "ph_globe"
        "cloud" -> "ph_share_network"
        "agents" -> "ph_robot"
        "reports" -> "ph_list_dashes"
        "me" -> "ph_user_circle"
        "llc" -> "ph_buildings"
        "commercial" -> "ph_buildings"
        "business" -> "ph_storefront"
        "suppliers" -> "ph_truck"
        "services" -> "ph_handshake"
        "bird" -> "ph_bird"
        "shield-check" -> "ph_shield_check"
        "magnifying-glass" -> "ph_magnifying_glass"
        "percent" -> "ph_percent"
        "wallet" -> "ph_wallet"
        "calculator" -> "ph_calculator"
        SAVED -> "ph_star"
        else -> fallback
    }

    /** The assistant vertical's icon is drawn in the .ai-nav-icon gradient wherever it appears. */
    fun gradient(name: String): Boolean = name == "assistant"
}
