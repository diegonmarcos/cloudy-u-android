package com.diegonmarcos.cloudc3

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #2472 who draws the whole UI: the native screens, the wasm build, or the bundled html page. */
enum class UiSource(val id: String, val label: String) {
    APK("apk", "APK"), WASM("html-wasm", "html-wasm"), JS("html-js", "html-js");

    companion object {
        fun of(id: String?): UiSource = entries.firstOrNull { it.id == id } ?: APK
    }
}

/** The declaration of the html-js source: the app dataset [UiSourceDecl.DATASET], read at run time. */
data class UiSourceDecl(
    val version: Int,
    val sha256: String,
    val wasmBuilt: Boolean,
    val wasmWhy: String,
    val routes: Map<String, String>,
    val aliases: Map<String, String>,
) {
    /** The page hash (without `#/`) for a native section; home when the page has no such section. */
    fun route(section: String?): String = routes[section] ?: routes["home"].orEmpty()

    /** The native section of the page at [url] (`...#/network/vpn/t0` = network); null when its hash names none. */
    fun section(url: String?): String? {
        val head = url?.substringAfter('#', "")?.trimStart('/')?.substringBefore('/').orEmpty()
        return aliases[head] ?: routes.entries.firstOrNull { it.value.substringBefore('/') == head }?.key
    }

    companion object {
        const val DATASET = "ui-source"

        /** Nothing fetched yet (no Cloud Store, or not synced): the page opens at its own start and no section is mapped. */
        val NONE = UiSourceDecl(0, "", false, "No declaration has been fetched from Cloud Store yet.", emptyMap(), emptyMap())

        fun parse(json: String): UiSourceDecl {
            val o = Json.parseToJsonElement(json).jsonObject
            fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content
            val wasm = o.getValue("wasm").jsonObject
            return UiSourceDecl(
                o.getValue("version").jsonPrimitive.int, o.text("page_sha256"),
                wasm.getValue("built").jsonPrimitive.boolean, wasm.text("why"),
                o.getValue("routes").jsonObject.mapValues { it.value.jsonPrimitive.content },
                o.getValue("aliases").jsonObject.mapValues { it.value.jsonPrimitive.content },
            )
        }
    }
}

/** What the shell draws. The chosen source replaces the whole UI, except native Configs and a session opened by a deep link. */
class UiSourceState(initial: UiSource) {
    var source by mutableStateOf(initial)
        private set

    /** The source was asked for from inside Configs, so it shows over Configs too. */
    var opened by mutableStateOf(false)

    /** A deep link names a native page: the APK UI for this session, until a source is chosen again. */
    var apkForLink by mutableStateOf(false)

    fun shown(tab: String?): Boolean = !apkForLink && source != UiSource.APK && (opened || tab != "configs")

    fun choose(to: UiSource) {
        source = to
        apkForLink = false
        opened = to != UiSource.APK
    }
}
