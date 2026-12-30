package com.diegonmarcos.cloudnav

import android.util.Base64
import com.diegonmarcos.superapp.bottomnav.NavDecl

/**
 * Data-driven shell config. Single source of truth = build.json::ui.*,
 * baked into BuildConfig as base64 JSON by app/build.gradle (FIRE RULE #6 —
 * never hardcode the tab / island / category lists in Kotlin).
 */
object NavConfig {

    private fun decode(b64: String): String =
        try { String(Base64.decode(b64, Base64.DEFAULT)) } catch (t: Throwable) { "[]" }

    /** #868 THE nav declaration: build.json::ui.bottom_nav + ui.sections + ui.default_section,
     *  parsed by libs:bottomnav. The island's items are its bottom sections; a section's pages
     *  are the strip its host fragment draws. */
    val decl: NavDecl by lazy {
        NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)
    }

    val islands: List<SearchIsland> by lazy { NavDeclarations.islands(decode(BuildConfig.UI_SEARCH_ISLANDS_B64)) }

    val placeCategories: List<PlaceCategory> by lazy { NavDeclarations.placeCategories(decode(BuildConfig.UI_PLACES_CATEGORIES_B64)) }

    val poiDetailFields: List<PoiField> by lazy { NavDeclarations.poiDetailFields(decode(BuildConfig.UI_POI_DETAIL_FIELDS_B64)) }

    val searchScopes: List<SearchScope> by lazy { NavDeclarations.searchScopes(decode(BuildConfig.UI_SEARCH_SCOPES_B64)) }

    val defaultScope: String get() = BuildConfig.UI_DEFAULT_SEARCH_SCOPE.ifBlank { "city" }

    val cockpitModes: List<CockpitMode> by lazy { NavDeclarations.cockpitModes(decode(BuildConfig.UI_COCKPIT_MODES_B64)) }

    /** build.json::ui.day_timeline: the Tracker > Timeline day rules (stay radius, dwell, address fields). */
    val dayRules: com.diegonmarcos.cloudnav.tracker.DayRules by lazy {
        com.diegonmarcos.cloudnav.tracker.DayRules.fromJson(decode(BuildConfig.UI_DAY_TIMELINE_B64))
    }

    val defaultCockpitMode: String
        get() = BuildConfig.UI_DEFAULT_COCKPIT_MODE.ifBlank { cockpitModes.firstOrNull()?.id ?: "car" }

}
