package com.diegonmarcos.cloudnav.maps

import android.util.Base64

/**
 * Providers available to the Maps stack — reverse-geocoders (city +
 * neighborhood) and POI lookups (restaurant + shop names). The list is
 * data-driven from `build.json::ui.maps_providers` and baked into
 * BuildConfig at gradle config time. Add a new provider by editing
 * build.json + rebuilding — no Kotlin edits required here.
 *
 * `kind`         what slot(s) this provider fills — `"reverse"` /
 *                `"poi"` / both.
 * `host`         where it runs:
 *                  • `free-noauth`   public free endpoint, no account.
 *                  • `free-account`  free tier, requires signup + key.
 *                  • `paid`          billing account required.
 *                  • `self`          our own deployment (not necessarily
 *                                    online yet — check `endpoint`).
 * `requiresApiKey`  whether [MapsApiKeyPrefs] needs to look up a key
 *                   for this provider's [endpoint] template.
 * `endpoint`     URL template — placeholders `{lat}`, `{lon}`, `{key}`.
 *                Substituted at call time by [MapsProviderClient].
 */
object MapsProviders {
    /** The declared list, decoded from the base64 JSON baked at gradle time. */
    fun loadFromBuildConfig(): List<MapsProvider> =
        PlaceRequests.providers(String(Base64.decode(BuildConfig.UI_MAPS_PROVIDERS_B64, Base64.NO_WRAP)))

    /** Filter [all] to providers that can serve the given slot id
     *  (`"reverse"` or `"poi"`). */
    fun forKind(all: List<MapsProvider>, kind: String): List<MapsProvider> =
        all.filter { it.kinds.contains(kind) }
}
