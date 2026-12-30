package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudcalc.ui.LocalCalcSession
import com.diegonmarcos.cloudcalc.ui.ExchangeHost
import com.diegonmarcos.cloudcalc.ui.ExchangePage
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The browser language's decimal separator, and its grouping mark. */
@JsFun("() => new Intl.NumberFormat().formatToParts(12345.6).find(p => p.type === 'decimal').value")
private external fun jsDecimal(): String

@JsFun("() => (new Intl.NumberFormat().formatToParts(12345.6).find(p => p.type === 'group') || { value: ',' }).value")
private external fun jsGroup(): String

/** The browser zone's offset from UTC at [ms], in ms. */
@JsFun("(ms) => -new Date(ms).getTimezoneOffset() * 60000")
private external fun jsOffset(ms: Double): Double

/** ISO 4217 codes the browser knows. */
@JsFun("(c) => !Intl.supportedValuesOf || Intl.supportedValuesOf('currency').includes(c)")
private external fun jsIsCurrency(code: String): Boolean

@JsFun("(s) => s.normalize('NFD').replace(/\\p{Mn}+/gu, '')")
private external fun jsUnaccent(s: String): String

private class BrowserLocale : ExchangeLocale {
    override val decimal: Char = jsDecimal().first()
    override val group: Char = jsGroup().first()

    override fun number(plain: String, decimals: Int): String {
        val body = plain.removePrefix("-")
        val whole = body.substringBefore('.').reversed().chunked(3).joinToString(group.toString()).reversed()
        val frac = body.substringAfter('.', "")
        return (if (plain.startsWith("-")) "-" else "") + whole + (if (frac.isEmpty()) "" else "$decimal$frac")
    }

    override fun stamp(ms: Long): String {
        val offset = { at: Long -> jsOffset(at.toDouble()).toLong() }
        return FleetClock.dMonY(ms, offset) + ", " + FleetClock.hm(ms, offset)
    }
}

private fun fold(s: String): String = jsUnaccent(s).lowercase().replace('đ', 'd').replace('ł', 'l').replace("ʻ", "")

private val book: CurrencyBook by lazy { CurrencyBook(CurrencyBook.parse(webCurrencies), ::fold) }

/**
 * Exchange in the browser. The ECB feed the phone's engine downloads sends no CORS header, so the page reads the same ECB reference rates from the
 * feed build.json declares for the web (spec.web_source_url), keeps the table in this browser, and does not follow the location.
 */
private class BrowserExchangeHost(private val platform: AppPlatform, mode: Declarations.Mode) : ExchangeHost {
    private val spec = ExchangeCore.spec(mode)
    private val declared = Json.parseToJsonElement(mode.spec).jsonObject
    private val url = declared.getValue("web_source_url").jsonPrimitive.content
    private val kv = platform.kv("exchange")

    override val locale: ExchangeLocale = BrowserLocale()

    override fun load(defaults: ExchangeCore.State): ExchangeCore.State {
        val targets = kv.getString("targets")?.split(',')?.filter { it.isNotEmpty() } ?: defaults.targets
        val active = kv.getInt("active", 0).takeIf { it in 0..targets.size } ?: 0
        return ExchangeCore.State(kv.getString("source") ?: defaults.source, kv.getString("amount") ?: defaults.amount, targets, active)
    }

    override fun save(state: ExchangeCore.State) {
        kv.putString("source", state.source); kv.putString("amount", state.amount)
        kv.putString("targets", state.targets.joinToString(",")); kv.putInt("active", state.active)
    }

    override var sourceManual: Boolean = false

    override fun cached(): ExchangeCore.Table? = kv.getString("rates")?.let { stored ->
        val perBase = stored.split(',').associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
        ExchangeCore.Table(perBase, kv.getLong("updated", 0L), false)
    }

    /** Null when the feed did not answer with a table. */
    private suspend fun fetch(): ExchangeCore.Table? {
        val reply = platform.http.send(FleetRequest(url, anonymous = true))
        if (!reply.ok) return null
        val rates = runCatching { Json.parseToJsonElement(reply.body).jsonObject["rates"] as? JsonObject }.getOrNull() ?: return null
        val perBase = rates.mapValues { (it.value as JsonPrimitive).content.toDouble() } + (spec.base to 1.0)
        val now = FleetClock.nowMs()
        kv.putString("rates", perBase.entries.joinToString(",") { "${it.key}=${it.value}" }); kv.putLong("updated", now)
        return ExchangeCore.Table(perBase, now, false)
    }

    private fun offline() = (cached() ?: ExchangeCore.Table(emptyMap(), 0L, true)).copy(offline = true)

    override suspend fun engineRows(): List<CurrencyRow> = cached()?.perBase?.keys?.map { CurrencyRow(it, "") }.orEmpty()
    override suspend fun read(codes: List<String>): ExchangeCore.Table = cached() ?: ExchangeCore.Table(emptyMap(), 0L, false)
    override suspend fun refresh(codes: List<String>, force: Boolean): ExchangeCore.Table {
        val kept = cached()
        if (!force && kept != null && FleetClock.nowMs() - kept.updatedMs < HOUR_MS) return kept
        return fetch() ?: offline()
    }

    override fun pickList(engine: List<CurrencyRow>, extra: List<String>): List<CurrencyRow> = book.pickList(engine, extra)
    override fun search(codes: List<String>, titles: Map<String, String>, query: String): List<String> = book.search(codes, titles, query)
    override fun isCurrency(code: String): Boolean = jsIsCurrency(code)

    @Composable
    override fun rememberGeoGranted(): Boolean = false
    override suspend fun locationCurrency(): String? = null

    @Composable
    override fun info(sourceName: String): String =
        fleetString("ex_info_body_web").fleetFormat(sourceName, declared.getValue("web_source_name").jsonPrimitive.content)

    /** The browser's back button leaves the page; the picker closes by its own button. */
    @Composable
    override fun OnBack(back: () -> Unit) {}

    private companion object {
        const val HOUR_MS = 3_600_000L
    }
}

@Composable
fun WebExchange(mode: Declarations.Mode) {
    val history = LocalCalcSession.current
    val platform = LocalAppPlatform.current
    val host = remember(mode.id) { BrowserExchangeHost(platform, mode) }
    ExchangePage(mode, host, null, {}) { k -> history.remember(Logic.Entry(mode.id, "${k.amount} ${k.from} to ${k.to}", "${k.result} ${k.to}"), 200) }
}
