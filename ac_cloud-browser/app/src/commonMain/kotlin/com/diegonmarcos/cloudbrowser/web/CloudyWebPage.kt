package com.diegonmarcos.cloudbrowser.web

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudbrowser.sites.appLinks
import com.diegonmarcos.cloudbrowser.sites.list
import com.diegonmarcos.cloudbrowser.sites.obj
import com.diegonmarcos.cloudbrowser.sites.objects
import com.diegonmarcos.cloudbrowser.sites.text
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonObject

/** Cloudy's five tabs (ui.sections[cloudy].pages) from the declaration the APK bakes. */
@Composable
internal fun CloudyWebPage(page: String?, sites: JsonObject, http: FleetHttpEngine, open: (String) -> Unit) {
    val cloudy = sites["cloudy"].obj()
    var links by remember { mutableStateOf<Map<String, String>?>(null) }
    // the web apps' addresses, the same app-links.json the APK fetches
    LaunchedEffect(Unit) {
        val reply = http.send(FleetRequest(cloudy["webapps"].obj()["links_url"].text(), anonymous = true))
        links = if (reply.ok) appLinks(reply.body) else emptyMap()
    }
    Listing("cloudy:${page.orEmpty()}") {
        when (page) {
            "webapps" -> webapps(cloudy["webapps"].obj(), links, open)
            "gh_pages" -> {
                heading("GitHub Pages")
                items(cloudy["gh_pages"].objects()) { val u = it["url"].text(); Line(it["name"].text(), u) { open(u) } }
            }
            "c3_urls" -> {
                heading("Containers")
                items(cloudy["routes"].objects().filter { it["container"].text().isNotEmpty() }) { r ->
                    val public = r["public_url"].text()
                    val private = r["private_url"].text()
                    Line(r["container"].text(), listOf(r["category"].text(), public, private).filter { it.isNotEmpty() }.joinToString("  "),
                        if (private.isNotEmpty()) "Private" else "", { open(webAddress(private)) }, if (public.isNotEmpty()) ({ open(webAddress(public)) }) else null)
                }
            }
            "local" -> {
                heading("Cloud Webserver (runs on the phone)")
                items(cloudy["webserver"].obj()["endpoints"].objects()) { Line("${it["title"].text()}  ${it["name"].text()}:${it["port"].text()}", it["summary"].text()) }
            }
            else -> lnktree(cloudy["lnktree"].obj(), open)
        }
    }
}

private fun webAddress(u: String) = if ("://" in u) u else "https://$u"

private fun LazyListScope.webapps(decl: JsonObject, links: Map<String, String>?, open: (String) -> Unit) {
    val base = decl["site_data_url"].text().substringBefore("/__data.json")
    if (base.isNotEmpty()) item { Line("All WebApps", base) { open(base) } }
    for (category in decl["categories"].objects()) {
        heading(category["label"].text())
        items(category["members"].objects()) {
            // a member with no address is listed and inert, never dropped
            val url = links?.get(it["link_id"].text())
            val missing = if (links == null) "Loading the address" else "No web address"
            Line(it["label"].text(), url ?: missing, onClick = url?.let { u -> { open(u) } })
        }
    }
}

private fun LazyListScope.lnktree(decl: JsonObject, open: (String) -> Unit) {
    val links = decl["links"].obj()
    val pages = decl["pages"].obj()
    fun LazyListScope.node(section: String, page: JsonObject, path: String) {
        val id = page["id"].text()
        val own = pages["$section/$id"].obj()
        val url = own["link"].text().ifEmpty { links[id].text() }
        val label = path + page["label"].text().ifEmpty { id }
        item { Line(label, url, onClick = if (url.isNotEmpty()) ({ open(webAddress(url)) }) else null) }
        items(own["items"].list().map { it.obj() }) { entry ->
            val u = entry["url"].text().ifEmpty { entry["link"].text() }
            Line("    " + entry["label"].text().ifEmpty { entry["title"].text() }, u, onClick = if (u.isNotEmpty()) ({ open(webAddress(u)) }) else null)
        }
        for (child in page["pages"].objects()) node(section, child, "$label › ")
    }
    for (section in decl["sections"].objects()) {
        heading(section["label"].text())
        for (page in section["pages"].objects()) node(section["id"].text(), page, "")
    }
}
