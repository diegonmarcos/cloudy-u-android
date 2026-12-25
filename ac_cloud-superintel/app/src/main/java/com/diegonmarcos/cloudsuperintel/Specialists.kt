package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import com.diegonmarcos.superapp.fleetdata.MlRow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2217 / #2336 Models > Specialists Lite and Specialists Tiny: every small model of the fleet, one table per tier, from THE
 * catalogue (the fleet dataset `ml-catalog`, libs:fleet-data-client [MlCatalog], which Cloud C3 > AGI > Models draws too):
 * gateway experts, local ML libs, build-time ML libs and reference rows. Nothing is restated here; only the state is this
 * phone's (PackageManager, the installed model files) and the gateway's live answer (GET /v1/experts, kept on disk).
 */
object Specialists {
    const val LITE = "lite"
    const val TINY = "tiny"

    enum class State(val wire: String) { INSTALLED("installed"), NOT_INSTALLED("not_installed"), GATEWAY_READY("gateway_ready"), GATEWAY_MISSING("gateway_not_installed"), DISABLED("disabled"), REFERENCE("reference"), GATEWAY_UNKNOWN("gateway_unknown"), COMPILED_IN("compiled_in") }

    data class Row(
        val id: String,
        val label: String,
        val description: String,
        val tier: String,
        val task: String,
        val bytes: Long?,
        val runtime: String,
        val licence: String,
        val state: State,
        /** gateway | store (a fleet lib or a reference row) | build (compiled in) */
        val source: String,
        val installable: Boolean,
        val pkg: String?,
        val asset: String?,
        val group: String?,
        /** The catalogue's kind (MlRow), its category, where it runs and the apps that use it. */
        val kind: String = MlRow.GATEWAY,
        val category: String = "",
        val runsOn: String = "",
        val apps: List<String> = emptyList(),
    )

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /**
     * The gateway's device experts as rows (`experts` = the GET /v1/experts answer, or null when none is known). [device]
     * is the state ON THIS PHONE per id (the binder's specialists() rows): a specialist that answers here (ready or
     * installed) shows Installed whatever the gateway says; otherwise the gateway's state is shown.
     */
    fun gatewayRows(experts: JSONObject?, device: Map<String, String> = emptyMap()): List<Row> = experts?.optJSONArray("experts").objects().filter { it.optBoolean("device") }.map { e ->
        val state = when {
            device[e.getString("id")] == "ready" || device[e.getString("id")] == "installed" -> State.INSTALLED
            e.optString("state") == "ready" -> State.GATEWAY_READY
            e.optString("state") == "disabled" -> State.DISABLED
            else -> State.GATEWAY_MISSING
        }
        Row(
            id = e.getString("id"), label = e.optString("label", e.getString("id")), description = e.optString("task"),
            tier = e.optString("tier"), task = e.optString("task"),
            bytes = if (e.has("declared_bytes")) e.optLong("declared_bytes") else if (e.has("bytes_on_disk")) e.optLong("bytes_on_disk") else null,
            runtime = e.optString("runtime"), licence = e.optString("licence"), state = state, source = "gateway",
            installable = e.optString("runtime") == "onnx", pkg = null, asset = null, group = null,
        )
    }

    private fun gatewayCategory(task: String) = if (task.startsWith("tabular/")) "Tabular" else "Text"

    /**
     * The rows of one tier: the catalogue's, in its order, each with its state on this phone; then any device expert the
     * gateway answers that the catalogue does not list yet. With no catalogue (Cloud Store not serving it yet) the gateway's
     * device experts are still listed.
     */
    fun page(tier: String, catalog: MlCatalog?, experts: JSONObject?, device: Map<String, String> = emptyMap(), installed: (String) -> Boolean): List<Row> {
        val live = gatewayRows(experts, device).associateBy { it.id }
        val answered = experts?.optJSONArray("experts").objects().associateBy { it.optString("id") }
        val listed = catalog?.tier(tier).orEmpty().map { m ->
            val state = when (m.kind) {
                MlRow.GATEWAY -> live[m.id]?.state ?: when {
                    device[m.id] == "ready" || device[m.id] == "installed" -> State.INSTALLED
                    else -> when (answered[m.id]?.optString("state")) {
                        null -> State.GATEWAY_UNKNOWN
                        "ready" -> State.GATEWAY_READY
                        "disabled" -> State.DISABLED
                        else -> State.GATEWAY_MISSING
                    }
                }
                MlRow.LOCAL -> if (installed(m.pkg)) State.INSTALLED else State.NOT_INSTALLED
                MlRow.BUILD_TIME -> State.COMPILED_IN
                else -> State.REFERENCE
            }
            Row(
                id = m.id, label = m.label, description = m.description, tier = m.tier, task = m.task,
                bytes = live[m.id]?.bytes ?: m.sizeBytes, runtime = m.runtime, licence = m.licence, state = state,
                source = when (m.kind) { MlRow.GATEWAY -> "gateway"; MlRow.BUILD_TIME -> "build"; else -> "store" },
                installable = m.kind == MlRow.LOCAL || (m.kind == MlRow.GATEWAY && m.where == "both" && m.runtime == "onnx"),
                pkg = m.pkg.ifEmpty { null }, asset = m.asset.ifEmpty { null }, group = m.group.ifEmpty { null },
                kind = m.kind, category = m.category, runsOn = m.runsOn, apps = m.apps,
            )
        }
        val ids = listed.map { it.id }.toSet()
        return listed + live.values.filter { it.tier == tier && it.id !in ids }.map { it.copy(category = gatewayCategory(it.task), runsOn = "gateway + phone") }
    }

    /**
     * The action the page offers for a row. Gateway rows: Install when the phone lacks it, Remove when its files are here.
     * A gateway-only expert gets Open on the gateway; build-time and reference rows get none.
     * Fleet lib rows (#2217 A3): an installable lib APK gets Install when its package is not on the phone and Update when it
     * is and [updates] (StoreLibInstall.updates: the fleet release is newer) names it; reference rows get none.
     */
    fun action(r: Row, device: Map<String, String>, updates: Set<String> = emptySet()): String? = when {
        r.source == "store" -> when {
            !r.installable || r.pkg == null -> null
            r.state == State.NOT_INSTALLED -> ACTION_INSTALL
            r.state == State.INSTALLED && r.id in updates -> ACTION_UPDATE
            else -> null
        }
        r.source != "gateway" -> null
        r.runsOn == "gateway" -> ACTION_OPEN
        r.runtime == "onnx" -> if (device[r.id] == "installed") ACTION_REMOVE else ACTION_INSTALL
        r.id in com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.NEEDS_BUNDLE -> if (device[r.id] == "ready") null else ACTION_INSTALL
        else -> null
    }

    const val ACTION_INSTALL = "install"
    const val ACTION_REMOVE = "remove"
    const val ACTION_UPDATE = "update"
    const val ACTION_OPEN = "open"

    /** The filter chips of a page, in order. */
    enum class Filter { ALL, INSTALLED, UPDATES, MISSING, GATEWAY, LOCAL, BUILD_TIME, REFERENCE }

    fun filter(rows: List<Row>, f: Filter, updates: Set<String>): List<Row> = rows.filter { r ->
        when (f) {
            Filter.ALL -> true
            Filter.INSTALLED -> r.state == State.INSTALLED
            Filter.UPDATES -> r.id in updates
            Filter.MISSING -> r.installable && r.state != State.INSTALLED
            Filter.GATEWAY -> r.kind == MlRow.GATEWAY
            Filter.LOCAL -> r.kind == MlRow.LOCAL
            Filter.BUILD_TIME -> r.kind == MlRow.BUILD_TIME
            Filter.REFERENCE -> r.kind == MlRow.REFERENCE
        }
    }

    /** The page's groups: [MlCatalog.groups] over these rows (categories in declared order, build-time libs last, none dropped). */
    fun groups(catalog: MlCatalog?, rows: List<Row>): List<Pair<String, List<Row>>> {
        val (built, rest) = rows.partition { it.kind == MlRow.BUILD_TIME }
        val declared = catalog?.categories.orEmpty()
        val order = declared + rest.map { it.category }.filter { it !in declared }.distinct()
        return (order.map { c -> c to rest.filter { it.category == c } } + (MlCatalog.BUILD_TIME_GROUP to built)).filter { it.second.isNotEmpty() }
    }

    /** The served catalogue (FleetData keeps the last good copy), else null. Call off the main thread. */
    fun catalog(ctx: Context): MlCatalog? = runCatching { FleetData.get(ctx, MlCatalog.DATASET) { MlCatalog.parse(it) } }.getOrNull()

    /** One row of the binder's list() / status(): id, label, tier, category, kind, task, state, bytes, runs on, package. */
    fun encode(r: Row): String = listOf(r.id, r.label, r.tier, r.category, r.kind, r.task, r.state.wire, r.bytes?.toString().orEmpty(), r.runsOn, r.pkg.orEmpty())
        .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }

    /** The gateway's /v1/experts over the mesh (the base URL baked from the fleet declaration), else null. */
    /** #2217 A3 GET /v1/experts through the gateway's doors (mesh, then the public address with the fleet bearer); null = no door answered a list. */
    fun fetchExperts(doors: List<com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.Door>): JSONObject? =
        runCatching {
            com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.getThrough(doors, "/v1/experts",
                com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists::httpGet).body?.let { JSONObject(it) }
        }.getOrNull()

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "specialists-experts.json")

    /** Live answer (kept on disk), else the last one kept, else null. Call off the main thread. */
    fun experts(
        ctx: Context,
        doors: List<com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.Door> = com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists.gatewayDoors(ctx),
    ): JSONObject? {
        val live = fetchExperts(doors)
        if (live != null) {
            runCatching { cacheFile(ctx).writeText(live.toString()) }
            return live
        }
        return runCatching { JSONObject(cacheFile(ctx).readText()) }.getOrNull()
    }

    /** The last gateway answer kept on disk, with no network call (the binder's specialists() must answer at once). */
    fun cachedExperts(ctx: Context): JSONObject? = runCatching { JSONObject(cacheFile(ctx).readText()) }.getOrNull()

    fun installed(ctx: Context): (String) -> Boolean = { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
    }

    /** Human size, binary units, as the Store prints it. */
    fun size(bytes: Long?): String = when {
        bytes == null -> ""
        bytes == 0L -> "0"
        bytes < 1024L * 1024L -> "%.0f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / 1048576.0)
    }
}
