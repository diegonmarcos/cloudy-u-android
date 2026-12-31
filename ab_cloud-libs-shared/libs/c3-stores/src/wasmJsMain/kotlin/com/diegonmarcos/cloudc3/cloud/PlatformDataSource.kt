package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #2358 the browser source of [C3Data]: the documents build.json::web.docs names (each is the C3Doc it serves), the same build.json parts and data
 * files app/build.gradle bakes into BuildConfig. The composites and the two comma lists are put together here as that gradle does.
 */
@JsFun("(at) => new Date(at).getTimezoneOffset()")
private external fun timezoneOffsetMinutes(atMs: Double): Int

actual fun platformDataSource(): C3DataSource = object : C3DataSource {
    // the clock texts read the browser's zone, as MainActivity installs the device's
    init {
        C3Clock.offsetMs = { at -> -timezoneOffsetMinutes(at.toDouble()) * 60_000L }
        // #2495 WatchTower's texts live in their own values file; the generated host reads strings.xml only
        // #2503 only an app that declares the document has these texts (Cloud C3 does)
        docs.document("WATCHTOWER_STRINGS")?.let { xml ->
            WasmFleetResources.strings += Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""").findAll(xml).associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") }
        }
    }

    private val docs get() = FleetPlatform.current.docs
    private fun obj(name: String) = Json.parseToJsonElement(docs.require(name)).jsonObject
    private fun csv(name: String) = (Json.parseToJsonElement(docs.require(name)) as JsonArray).joinToString(",") { it.jsonPrimitive.content }

    override fun document(doc: C3Doc): String = when (doc) {
        C3Doc.UI_BOTTOM_NAV -> csv(doc.name)
        // the declared mesh legs are the phone's cleartext ones; a page served over https may only call https (mixed content is refused)
        C3Doc.C3_OPS_MESH_URLS -> csv(doc.name).split(',').filter { it.startsWith("https://") }.joinToString(",")
        C3Doc.ORCH_FLOW -> JsonObject(obj(doc.name) + ("ci_taxonomy" to obj("CI_TAXONOMY"))).toString()
        C3Doc.CONTAINER_PROJECTS -> JsonObject(obj(doc.name) + ("lifecycle" to obj("CONTAINER_LIFECYCLE")) + ("category_tree" to obj("CATEGORY_TREE"))).toString()
        C3Doc.ALERT_CHANNELS -> JsonObject(obj(doc.name) + ("layout" to obj("ALERT_LAYOUT"))).toString()
        else -> docs.require(doc.name)
    }
}
