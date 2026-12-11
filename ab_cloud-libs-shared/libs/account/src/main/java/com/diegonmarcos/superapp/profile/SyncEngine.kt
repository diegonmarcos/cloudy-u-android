package com.diegonmarcos.superapp.profile

import android.content.Context
import org.json.JSONObject

/**
 * #2091 P4 THE SYNC ENGINE of Cloud Me (it was Cloud Account's job). Pure: the JVM suite runs every rule on fixtures, and the Drift and Sync now pages
 * call only this. It compares the declared file the repo holds (S, read through Cloud Drive's door) with what each app holds on the device (R, what
 * [AccountRuntime] reads over the fleet IPC) and says, PER APP and PER LANE, where each field stands:
 *
 *   IN_SYNC          the repo and the device hold the same value;
 *   DRIFTED          both hold a value and they differ (the repo moved, or there is no record of a last sync: the declared file wins, as Push always did);
 *   MISSING          the repo declares a value and the app holds none;
 *   NEWER_ON_DEVICE  the app holds a value the repo does not, or the repo still holds what the last sync pushed and the app has moved off it.
 *
 * Two LANES, split by the declared markers of the page (data, never a name in Kotlin): SECRETS go repo to device only (a secret that is newer on the
 * device is shown, never pulled); CONFIGS go both ways (a newer device value is pulled into the declared copy and committed back through the door).
 * A field the app did not OBSERVE is never drift ("the keyboard cannot say" is not "the keyboard disagrees"). No value is held in a [Row]: states, paths
 * and apps only; values are compared by fingerprint.
 */
object SyncEngine {
    enum class Lane { SECRETS, CONFIGS }
    enum class State { IN_SYNC, DRIFTED, MISSING, NEWER_ON_DEVICE }

    data class Row(val path: String, val app: String, val lane: Lane, val state: State)

    /** The lane of a field: SECRETS when its path holds one of the declared markers (case-insensitive), else CONFIGS. */
    fun laneOf(path: String, markers: List<String>): Lane {
        val p = path.lowercase()
        return if (markers.any { it.isNotBlank() && p.contains(it.lowercase()) }) Lane.SECRETS else Lane.CONFIGS
    }

    /** What a value is remembered by: a fingerprint of its canonical JSON, never the value. */
    fun fp(v: Any): String = VaultMigration.sha256(AccountDrift.canonical(v)).take(16)

    /**
     * [repo] and [device] are [AccountDrift.leaves] maps, [observed] the paths the apps reported, [baseline] path -> [fp] of the value the last Sync now
     * pushed. A path neither side holds, or the device did not observe, is not a row.
     */
    fun classify(repo: Map<String, Any>, device: Map<String, Any>, observed: Set<String>, baseline: Map<String, String>, markers: List<String>, apps: List<AccountDrift.App>): List<Row> =
        (repo.keys + device.keys).toSortedSet().mapNotNull { p ->
            if (p !in observed) return@mapNotNull null
            val r = repo[p]; val d = device[p]
            val state = when {
                r == null && d == null -> return@mapNotNull null
                d == null -> State.MISSING
                r == null -> State.NEWER_ON_DEVICE
                AccountDrift.canonical(r) == AccountDrift.canonical(d) -> State.IN_SYNC
                baseline[p] != null && baseline[p] == fp(r) -> State.NEWER_ON_DEVICE
                else -> State.DRIFTED
            }
            Row(p, AccountDrift.ownerOf(p, apps), laneOf(p, markers), state)
        }

    data class Cell(val inSync: Int = 0, val drifted: Int = 0, val missing: Int = 0, val newer: Int = 0) {
        val total: Int get() = inSync + drifted + missing + newer
        val attention: Int get() = drifted + missing + newer
        override fun toString() = "$inSync in sync, $drifted drifted, $missing missing, $newer newer on device"
    }

    data class AppDrift(val app: String, val label: String, val secrets: Cell, val configs: Cell) {
        val attention: Int get() = secrets.attention + configs.attention
    }

    private fun cell(rows: List<Row>) = Cell(rows.count { it.state == State.IN_SYNC }, rows.count { it.state == State.DRIFTED }, rows.count { it.state == State.MISSING }, rows.count { it.state == State.NEWER_ON_DEVICE })

    /** One line per declared app (declared order), then "" (fields no app consumes) when there are any. */
    fun perApp(rows: List<Row>, apps: List<AccountDrift.App>): List<AppDrift> =
        (apps.map { it.id to it.label } + ("" to "no app")).mapNotNull { (id, label) ->
            val mine = rows.filter { it.app == id }
            if (mine.isEmpty() && id.isEmpty()) null
            else AppDrift(id, label, cell(mine.filter { it.lane == Lane.SECRETS }), cell(mine.filter { it.lane == Lane.CONFIGS }))
        }

    /** What Sync now moves: repo to device for both lanes' DRIFTED and MISSING, device to repo for the CONFIGS lane's NEWER_ON_DEVICE. Secrets never leave the device. */
    data class Plan(val push: List<String>, val pull: List<String>, val heldBack: List<String>) {
        val empty: Boolean get() = push.isEmpty() && pull.isEmpty()
    }

    fun plan(rows: List<Row>): Plan = Plan(
        push = rows.filter { it.state == State.DRIFTED || it.state == State.MISSING }.map { it.path },
        pull = rows.filter { it.lane == Lane.CONFIGS && it.state == State.NEWER_ON_DEVICE }.map { it.path },
        heldBack = rows.filter { it.lane == Lane.SECRETS && it.state == State.NEWER_ON_DEVICE }.map { it.path },
    )

    /** The baseline after a run: [pushed] paths remember the repo value that went out, [pulled] paths are forgotten (the repo will hold the device's value next). */
    fun rebase(baseline: Map<String, String>, repo: Map<String, Any>, pushed: Collection<String>, pulled: Collection<String>): Map<String, String> {
        val out = LinkedHashMap(baseline)
        pushed.forEach { p -> repo[p]?.let { out[p] = fp(it) } }
        pulled.forEach { out.remove(it) }
        return out
    }

    /** The no-value summary line of a plan. */
    fun line(p: Plan): String = if (p.empty && p.heldBack.isEmpty()) "nothing to move" else
        "${p.push.size} to push to the apps, ${p.pull.size} to pull from the apps" + if (p.heldBack.isEmpty()) "" else ", ${p.heldBack.size} secret(s) newer on the device are held back (secrets only go repo to device)"
}

/** #2091 P4 The last-synced fingerprints ([SyncEngine.rebase]): one plain prefs file of path -> fingerprint, never a value. */
object SyncBaseline {
    private const val FILE = "sync_baseline"
    private const val K = "paths"

    fun load(ctx: Context): Map<String, String> =
        runCatching { JSONObject(ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(K, "{}") ?: "{}") }.getOrDefault(JSONObject()).let { o ->
            o.keys().asSequence().associateWith { o.optString(it) }
        }

    fun save(ctx: Context, m: Map<String, String>) { ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(K, JSONObject(m as Map<*, *>).toString()).apply() }
}
