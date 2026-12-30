package com.diegonmarcos.cloudbrowser.sites

import kotlinx.serialization.json.Json

/** link id -> address, from app-links.json (`{links:[{id,href}]}`, ui.cloudy.webapps.links_url); a link with no href is absent. */
fun appLinks(json: String?): Map<String, String> {
    val rows = runCatching { Json.parseToJsonElement(json ?: return emptyMap()).obj()["links"].objects() }.getOrNull() ?: return emptyMap()
    return rows.mapNotNull { o -> o["href"].text().takeIf { it.isNotBlank() && it != "null" }?.let { o["id"].text() to it } }.toMap()
}
