package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudcalc.Currencies
import com.diegonmarcos.cloudcalc.CurrencyRow
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Exchange
import com.diegonmarcos.cloudcalc.ExchangeGeo
import com.diegonmarcos.cloudcalc.ExchangeLocale
import com.diegonmarcos.cloudcalc.JavaExchangeLocale
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.engine.CalcApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2120 prefs: the location permission was asked once; the user picked the source by hand (the location no longer sets it). */
private const val GEO_ASKED = "exchange_geo_asked"
private const val SOURCE_MANUAL = "exchange_source_manual"

/** Finance > Exchange on the phone: the shared [ExchangePage] over the engine's rates, the app's prefs and the device's location. */
@Composable
fun ExchangeMode(mode: Declarations.Mode, geoCurrency: (Context) -> String? = { ExchangeGeo.currency(it) }) {
    val api = LocalCalcApi.current
    val ctx = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val host = remember(mode.id, locale) { AndroidExchangeHost(ctx, api, mode, JavaExchangeLocale(locale), geoCurrency) }
    val calc: CalcState? = LocalCalcState.current
    ExchangePage(
        mode, host, calc?.exchangeJump, { calc?.exchangeJump = null },
        calc?.let { state ->
            { k: ExchangeKept ->
                state.rememberOnce(
                    Logic.Entry(mode.id, "${k.amount} ${k.from} to ${k.to}", k.result + " " + k.to, kind = Logic.KIND_EXCHANGE,
                        meta = Logic.exchangeMeta(k.from, k.amount, k.to, k.rate, Exchange.spec(mode).sourceName, k.asOfMs)),
                    historyMax(),
                )
            }
        },
    )
}

private class AndroidExchangeHost(
    private val ctx: Context, private val api: CalcApi, mode: Declarations.Mode,
    override val locale: ExchangeLocale, private val geoCurrency: (Context) -> String?,
) : ExchangeHost {
    private val prefs = ctx.getSharedPreferences(Exchange.PREFS, Context.MODE_PRIVATE)
    private val spec = Exchange.spec(mode)
    private val store = Exchange.Store(prefs)
    private val rates = Exchange.Rates(api, Exchange.RateCache(prefs), spec.base, mode.options)

    override fun load(defaults: Exchange.State) = store.load(defaults)
    override fun save(state: Exchange.State) = store.save(state)
    override var sourceManual: Boolean
        get() = prefs.getBoolean(SOURCE_MANUAL, false)
        set(v) { prefs.edit().putBoolean(SOURCE_MANUAL, v).apply() }

    override fun cached(): Exchange.Table? = Exchange.RateCache(prefs).load()?.let { Exchange.Table(it.perBase, it.updatedMs, false) }
    override suspend fun engineRows(): List<CurrencyRow> = withContext(Dispatchers.IO) { Exchange.engineRows(api).map { CurrencyRow(it.name, it.title) } }
    override suspend fun read(codes: List<String>): Exchange.Table = withContext(Dispatchers.IO) { rates.read(codes) }
    override suspend fun refresh(codes: List<String>, force: Boolean): Exchange.Table = withContext(Dispatchers.IO) { rates.refresh(codes, force) }

    override fun pickList(engine: List<CurrencyRow>, extra: List<String>): List<CurrencyRow> = Currencies.book.pickList(engine, extra)
    override fun search(codes: List<String>, titles: Map<String, String>, query: String): List<String> = Currencies.search(codes, titles, query)
    override fun isCurrency(code: String): Boolean = Exchange.isCurrency(code)

    @Composable
    override fun rememberGeoGranted(): Boolean {
        var granted by remember { mutableStateOf(ExchangeGeo.granted(ctx)) }
        // asked through libs:perms (the one place that asks, P7); coarse and fine location are declared in build.json::perms and on the Perms page
        val ask = com.diegonmarcos.superapp.perms.rememberRawPermAsk { granted = it.values.any { v -> v } }
        LaunchedEffect(Unit) {
            if (!granted && !prefs.getBoolean(GEO_ASKED, false)) { prefs.edit().putBoolean(GEO_ASKED, true).apply(); runCatching { ask(ExchangeGeo.PERMISSIONS) } }
        }
        return granted
    }

    override suspend fun locationCurrency(): String? = withContext(Dispatchers.IO) { runCatching { geoCurrency(ctx) }.getOrNull() }

    @Composable
    override fun info(sourceName: String): String = stringResource(R.string.ex_info_body, sourceName)

    @Composable
    override fun OnBack(back: () -> Unit) = BackHandler(onBack = back)
}
