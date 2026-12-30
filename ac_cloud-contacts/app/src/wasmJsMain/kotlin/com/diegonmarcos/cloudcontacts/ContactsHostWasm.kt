package com.diegonmarcos.cloudcontacts

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.contacts.RawContact
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

actual fun contactsHost(platform: AppPlatform): ContactsHost = WebContactsHost(platform)

/** The browser: contacts are read from the fleet's CardDAV server with the visitor's session; imports and groups stay in this browser. */
private class WebContactsHost(private val platform: AppPlatform) : ContactsHost {
    private val store = platform.kv("contacts")
    override val device = false
    override val facts = BuildFacts(
        platform.docs.document("version").orEmpty(), platform.docs.document("sha").orEmpty(),
        platform.docs.document("buildTime").orEmpty(), platform.docs.document("stackLanguages").orEmpty(),
    )
    override val generation = 0
    override fun permissionGranted() = false
    override fun requestPermission() = Unit

    override suspend fun fetch(): Fetched {
        val imports = imports().flatMap { it.value }
        return try {
            Fetched(server() + imports)
        } catch (e: IllegalStateException) {
            Fetched(imports, e.message)
        }
    }

    private suspend fun dav(url: String, method: String, depth: String? = null, body: String? = null): String {
        val reply = platform.http.send(
            FleetRequest(
                url, method = method, body = body, contentType = body?.let { "application/xml; charset=utf-8" },
                headers = if (depth == null) emptyMap() else mapOf("Depth" to depth),
            ),
        )
        check(reply.code in 200..299) { "The contacts server refused this page (${if (reply.code < 0) reply.body else reply.code.toString()})." }
        return reply.body
    }

    /** Radicale: the signed-in principal, its collections, and each address book's vCards in one GET. */
    private suspend fun server(): List<RawContact> {
        val base = platform.docs.require("carddav").trimEnd('/')
        val who = dav(
            "$base/", "PROPFIND", "0",
            "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:current-user-principal/></d:prop></d:propfind>",
        )
        val principal = Regex("current-user-principal>\\s*<(?:\\w+:)?href>([^<]+)<").find(who)?.groupValues?.get(1)
        checkNotNull(principal) { "$base named no signed-in user: sign in to the fleet" }
        val list = dav("$base$principal", "PROPFIND", "1", "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>")
        val books = Regex("<(?:\\w+:)?response>(.*?)</(?:\\w+:)?response>", RegexOption.IGNORE_CASE).findAll(list.replace("\n", " "))
            .map { it.groupValues[1] }.filter { Regex("<(?:\\w+:)?addressbook\\b").containsMatchIn(it) }
            .mapNotNull { Regex("<(?:\\w+:)?href>([^<]+)<").find(it)?.groupValues?.get(1) }.toList()
        return books.flatMap { VCards.parse(dav("$base$it", "GET")) }
    }

    private fun imports(): Map<String, List<RawContact>> {
        val text = store.getString("imports") ?: return emptyMap()
        return Json.parseToJsonElement(text).jsonObject.mapValues { (source, list) ->
            list.jsonArray.map { it.jsonObject }.map { o ->
                fun text(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
                fun list(k: String) = o[k]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
                RawContact(
                    source, text("name"), list("phones"), list("emails"), text("org"), text("title"), list("urls"),
                    o["handles"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content },
                )
            }
        }
    }

    private fun save(all: Map<String, List<RawContact>>) {
        fun strings(l: List<String>) = JsonArray(l.map(::JsonPrimitive))
        val json = JsonObject(
            all.mapValues { (_, contacts) ->
                JsonArray(
                    contacts.map { c ->
                        JsonObject(
                            mapOf(
                                "name" to JsonPrimitive(c.name), "phones" to strings(c.phones), "emails" to strings(c.emails),
                                "org" to JsonPrimitive(c.org), "title" to JsonPrimitive(c.title), "urls" to strings(c.urls),
                                "handles" to JsonObject(c.handles.mapValues { JsonPrimitive(it.value) }),
                            ),
                        )
                    },
                )
            },
        )
        store.putString("imports", json.toString())
    }

    override fun replaceImport(source: String, contacts: List<RawContact>) = save(imports() + (source to contacts))
    override fun removeImport(source: String) = save(imports() - source)

    override var groups: String?
        get() = store.getString("assign")
        set(value) {
            if (value != null) store.putString("assign", value)
        }

    // a page cannot ask what is installed: every app channel says it opens in the browser
    override fun installed(pkg: String?) = pkg.isNullOrEmpty()
    override fun open(uri: String, pkg: String) {
        platform.actions.openUrl(uri)
    }

    @Composable
    override fun aiAction(): (() -> Unit)? = null

    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = Unit
}
