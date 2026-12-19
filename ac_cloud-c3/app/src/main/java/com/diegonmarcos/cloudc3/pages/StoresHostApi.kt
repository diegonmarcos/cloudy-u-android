package com.diegonmarcos.cloudc3.pages

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2149 P6 the per-host answers of c3-infra-api (`GET /hosts/:host/installed`, and for phones `GET /stores/phone/:host/state`) as the factory pages read them.
 * Installed carries the real memory of every container (docker stats MemUsage over its limit), so the Installed tab's memory column is a figure the host
 * reported, never an estimate: a container with no stats row is "-" with the API's note beside it.
 */
object StoresHostApi {
    data class Item(
        val name: String, val service: String, val declared: Boolean, val state: String, val status: String, val image: String,
        val memBytes: Long?, val memLimitBytes: Long?, val memPct: Double?, val cpuPct: Double?,
        val runningDigest: String, val latestDigest: String, val storeState: String, val note: String,
    )
    data class Installed(
        val host: String, val read: Boolean, val error: String, val hostMemUsed: Long?, val hostMemTotal: Long?, val containersMem: Long?, val items: List<Item>,
    )

    /** One row of GET /hosts/:host/history: a deploy (the deploy log) or a store state change / phone stage outcome, newest first. [ok] null = no verdict. */
    data class HistoryRow(val at: Long, val source: String, val item: String, val what: String, val ok: Boolean?, val durationMs: Long?, val detail: String)
    data class History(val host: String, val note: String, val rows: List<HistoryRow>)

    /** One item of a host's c3-store report (GET /stores/:host/state, #2150): state current | behind | downloading | ready | unknown | error, with the real reason and the download progress. */
    data class StoreItem(val id: String, val state: String, val reason: String, val download: String)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.d(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
    private fun JsonObject.b(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    /** Null when [text] is not a VM `installed` answer. */
    fun parseInstalled(text: String): Installed? = runCatching {
        val o = json.parseToJsonElement(text) as JsonObject
        val items = (o["items"] as? JsonArray ?: return null).mapNotNull { it as? JsonObject }.map { i ->
            Item(i.s("name"), i.s("service"), i.b("declared") ?: false, i.s("state"), i.s("status"), i.s("image"), i.l("mem_bytes"), i.l("mem_limit_bytes"), i.d("mem_pct"), i.d("cpu_pct"),
                i.s("running_digest"), i.s("latest_digest"), i.s("store_state"), i.s("note"))
        }
        Installed(o.s("host"), o.b("read") ?: false, o.s("error"), o.l("host_mem_used_bytes"), o.l("host_mem_total_bytes"), o.l("containers_mem_bytes"), items)
    }.getOrNull()

    /** Null when [text] is not a `history` answer. */
    fun parseHistory(text: String): History? = runCatching {
        val o = json.parseToJsonElement(text) as JsonObject
        val rows = (o["items"] as? JsonArray ?: return null).mapNotNull { it as? JsonObject }.map { i ->
            HistoryRow(i.l("at") ?: 0L, i.s("source"), i.s("item"), i.s("what"), i.b("ok"), i.l("duration_ms"), i.s("detail"))
        }
        History(o.s("host"), o.s("note"), rows)
    }.getOrNull()

    /** Defensive read of the c3-store state (the report may sit under `report` or at the top): item id to its state, reason and download text; null when it is not a state answer. */
    fun parseStoreState(text: String): Map<String, StoreItem>? = runCatching {
        val root = json.parseToJsonElement(text) as JsonObject
        val rep = (root["report"] as? JsonObject) ?: root
        val items = (rep["items"] as? JsonArray ?: return null).mapNotNull { it as? JsonObject }
        items.associate { i ->
            val dl = i["download"] as? JsonObject
            val fetch = i["fetch"] as? JsonObject
            val reason = listOf(i.s("reason"), i.s("detail"), fetch?.s("detail").orEmpty()).firstOrNull { it.isNotBlank() }.orEmpty()
            val dlText = dl?.let { d -> d.s("state").let { st -> if (st.isBlank() || st == "none") "" else st + (d.l("percent")?.let { " $it%" } ?: "") } }.orEmpty()
            i.s("id") to StoreItem(i.s("id"), i.s("state"), reason, dlText)
        }
    }.getOrNull()

    /** The memory column: "30.0 MB of 1.0 GB (2.9%)", only the figure when the limit is unknown, "-" when docker gave none. */
    fun memText(i: Item): String {
        val m = i.memBytes ?: return "-"
        val lim = i.memLimitBytes
        return if (lim != null && lim > 0) "${PhoneStoreReport.human(m)} of ${PhoneStoreReport.human(lim)}" + (i.memPct?.let { " ($it%)" } ?: "") else PhoneStoreReport.human(m)
    }

    fun hostMemText(h: Installed): String {
        val used = h.hostMemUsed; val total = h.hostMemTotal
        if (used == null || total == null) return "host memory not read"
        return "host memory ${PhoneStoreReport.human(used)} of ${PhoneStoreReport.human(total)}" + (h.containersMem?.let { ", containers ${PhoneStoreReport.human(it)}" } ?: "")
    }
}

/**
 * What the factory pages read from the per-host API, kept with its read time and the real error beside the last answer: the phones' Cloud Store reports
 * (`GET /stores/phone`, then each phone's state) and the Installed answer of the selected VM host.
 */
class HostLiveState {
    var phones by mutableStateOf<Map<String, PhoneStoreReport.Report>>(emptyMap())
    var phoneError by mutableStateOf("")
    var phoneAt by mutableStateOf(0L)
    val installed = mutableStateMapOf<String, StoresHostApi.Installed>()
    val installedError = mutableStateMapOf<String, String>()
    val installedAt = mutableStateMapOf<String, Long>()

    /** Every phone that reports, then each one's state; a failure keeps the last answers and names itself. */
    suspend fun refreshPhones(ctx: Context) {
        val live = ApiFleetLive(ctx.applicationContext)
        when (val r = live.get("/stores/phone")) {
            is FleetLive.Result.Failed -> phoneError = "/stores/phone: ${r.why}"
            is FleetLive.Result.Body -> {
                val hosts = runCatching { ((Json.parseToJsonElement(r.text) as JsonObject)["phones"] as JsonArray).mapNotNull { ((it as JsonObject)["host"] as? JsonPrimitive)?.contentOrNull } }.getOrNull()
                if (hosts == null) { phoneError = "/stores/phone: unreadable answer"; return }
                val next = phones.toMutableMap(); val errs = mutableListOf<String>()
                for (h in hosts) when (val s = live.get("/stores/phone/$h/state")) {
                    is FleetLive.Result.Body -> PhoneStoreReport.parse(s.text)?.let { next[h] = it } ?: errs.add("$h: unreadable state")
                    is FleetLive.Result.Failed -> errs.add("$h: ${s.why}")
                }
                phones = next; phoneAt = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs(); phoneError = errs.joinToString("; ")
            }
        }
    }

    /** The Installed answer of one VM host (memory from docker stats); one SSH probe on the API, cached there 30 s. */
    suspend fun refreshInstalled(ctx: Context, host: String) {
        when (val r = ApiFleetLive(ctx.applicationContext).get("/hosts/$host/installed")) {
            is FleetLive.Result.Body -> StoresHostApi.parseInstalled(r.text)?.let { installed[host] = it; installedError.remove(host); installedAt[host] = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() } ?: run { installedError[host] = "/hosts/$host/installed: unreadable answer" }
            is FleetLive.Result.Failed -> installedError[host] = "/hosts/$host/installed: ${r.why}"
        }
    }

    /** #2150 c3-store's per-item state of each VM host (daemon live on some hosts only: a host without a report is simply absent and says so). */
    val store = mutableStateMapOf<String, Map<String, StoresHostApi.StoreItem>>()
    val storeError = mutableStateMapOf<String, String>()

    suspend fun refreshStore(ctx: Context, host: String) {
        when (val r = ApiFleetLive(ctx.applicationContext).get("/stores/$host/state")) {
            is FleetLive.Result.Body -> StoresHostApi.parseStoreState(r.text)?.let { store[host] = it; storeError.remove(host) } ?: run { storeError[host] = "/stores/$host/state: unreadable answer" }
            is FleetLive.Result.Failed -> { store.remove(host); storeError[host] = "no c3-store report: ${r.why}" }
        }
    }

    val history = mutableStateMapOf<String, StoresHostApi.History>()
    val historyError = mutableStateMapOf<String, String>()

    /** One host's deploy / install history (GET /hosts/:host/history), VM or phone; a failure keeps the last answer and names itself. */
    suspend fun refreshHistory(ctx: Context, host: String) {
        when (val r = ApiFleetLive(ctx.applicationContext).get("/hosts/$host/history")) {
            is FleetLive.Result.Body -> StoresHostApi.parseHistory(r.text)?.let { history[host] = it; historyError.remove(host) } ?: run { historyError[host] = "/hosts/$host/history: unreadable answer" }
            is FleetLive.Result.Failed -> historyError[host] = "/hosts/$host/history: ${r.why}"
        }
    }

    /** Every VM's Installed answer, one after the other (each is one SSH probe on the API, cached there 30 s). */
    suspend fun refreshInstalledAll(ctx: Context, hosts: List<String>) { for (h in hosts) { refreshInstalled(ctx, h); refreshStore(ctx, h) } }

    companion object { val shared = HostLiveState() }
}
