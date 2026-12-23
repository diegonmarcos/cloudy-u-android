package com.diegonmarcos.cloudsuperintel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2217 slice A3: Models > Specialists Lite and Specialists Tiny, the small models this phone can run (or will run)
 * locally as the fallback when the C3 ML Routing gateway is off. One table per tier, rows merged from two declared
 * sources and nothing restated here:
 *  1. the gateway's experts (GET /v1/experts, its data/models.json): every row with device=true, with its tier, task,
 *     size, runtime and licence; the state is the gateway's (ready, not_installed, disabled) until the runtime install
 *     puts the file on this phone;
 *  2. EVERY member of the Cloud Store groups libs-l-ml (Lite-ML, 15) and libs-t-ml (Tiny-ML, 9) of
 *     constellation-fleet.json, with the Store's own label, description and installable flag: the two real lib APKs
 *     show whether they are installed and offer Install / Update through libs:appstore's installer (FleetInstall: the
 *     Store's own download, sha256 check and PackageInstaller session; specialists/StoreLibInstall); the reference rows
 *     stay reference rows (nothing to install). The Store's tabs are
 *     retired only after store-ml-parity.json proves all 24 are here unchanged (slice A6).
 * The last gateway answer is kept on disk, so the pages still list the gateway rows when it does not answer.
 */
object Specialists {
    const val LITE = "lite"
    const val TINY = "tiny"

    /** The Store groups and the tier each one is. */
    val STORE_GROUPS: Map<String, String> = linkedMapOf("libs-l-ml" to LITE, "libs-t-ml" to TINY)

    enum class State(val wire: String) { INSTALLED("installed"), NOT_INSTALLED("not_installed"), GATEWAY_READY("gateway_ready"), GATEWAY_MISSING("gateway_not_installed"), DISABLED("disabled"), REFERENCE("reference") }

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
        /** gateway | store */
        val source: String,
        val installable: Boolean,
        val pkg: String?,
        val asset: String?,
        val group: String?,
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

    /** Every member of the two Store groups, in the Store's order, with the Store's label, description and installable flag. */
    fun storeRows(fleet: JSONObject, installed: (String) -> Boolean): List<Row> {
        val groups = fleet.optJSONArray("groups").objects().associateBy { it.optString("id") }
        val catalogue = fleet.optJSONArray("catalogue").objects().associateBy { it.optString("id") }
        val apps = fleet.optJSONArray("apps").objects().associateBy { it.optString("id") }
        val out = ArrayList<Row>()
        for ((gid, tier) in STORE_GROUPS) {
            val g = groups[gid] ?: continue
            val members = g.optJSONArray("members") ?: continue
            for (i in 0 until members.length()) {
                val id = members.optString(i)
                val c = catalogue[id]
                val a = apps[id]
                val installable = c?.optBoolean("installable", a != null) ?: (a != null && !a.optBoolean("blocked"))
                val pkg = a?.optString("package")?.takeIf { it.isNotBlank() }
                val state = when {
                    !installable -> State.REFERENCE
                    pkg != null && installed(pkg) -> State.INSTALLED
                    else -> State.NOT_INSTALLED
                }
                out += Row(
                    id = id, label = c?.optString("label")?.takeIf { it.isNotBlank() } ?: a?.optString("label").orEmpty(),
                    description = c?.optString("description")?.takeIf { it.isNotBlank() } ?: a?.optString("description").orEmpty(),
                    tier = tier, task = "", bytes = null, runtime = if (a != null) "lib apk" else "reference", licence = "",
                    state = state, source = "store", installable = installable, pkg = pkg, asset = a?.optString("asset")?.takeIf { it.isNotBlank() }, group = gid,
                )
            }
        }
        return out
    }

    /** The rows of one tier: the gateway's first, then the Store's. */
    fun page(tier: String, experts: JSONObject?, fleet: JSONObject?, device: Map<String, String> = emptyMap(), installed: (String) -> Boolean): List<Row> =
        (gatewayRows(experts, device) + (fleet?.let { storeRows(it, installed) } ?: emptyList())).filter { it.tier == tier }

    /**
     * The action the page offers for a row. Gateway rows: Install when the phone lacks it, Remove when its files are here.
     * Store rows (#2217 A3): an installable lib APK gets Install when its package is not on the phone and Update when it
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
        r.runtime == "onnx" -> if (device[r.id] == "installed") ACTION_REMOVE else ACTION_INSTALL
        r.id in com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.NEEDS_BUNDLE -> if (device[r.id] == "ready") null else ACTION_INSTALL
        else -> null
    }

    const val ACTION_INSTALL = "install"
    const val ACTION_REMOVE = "remove"
    const val ACTION_UPDATE = "update"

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
