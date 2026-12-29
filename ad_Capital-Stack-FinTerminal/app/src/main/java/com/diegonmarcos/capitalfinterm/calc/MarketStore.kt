package com.diegonmarcos.capitalfinterm.calc

import android.content.Context
import com.diegonmarcos.capitalfinterm.AssetData
import com.diegonmarcos.capitalfinterm.ui.IndexHoldingsStore
import com.diegonmarcos.capitalfinterm.QuotesStore
import com.diegonmarcos.superapp.fleetdata.DataSource
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.FleetDataReader
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2465 the runtime dataset `pricing-market`, read as PerfStore reads its dataset: Cloud Store's provider when it has synced, else the client's own
 * reader over the published file, kept as last-known-good. Null only when both are empty (first run, offline): the pages then say so.
 */
object MarketStore {
    @Volatile var cached: Market? = null
        private set

    private class WebSource(private val quotesJson: String) : DataSource {
        override fun open(authority: String, path: String): InputStream? = runCatching {
            val c = URL(IndexHoldingsStore.publishedUrl(quotesJson, path) ?: return@runCatching null).openConnection() as HttpURLConnection
            c.connectTimeout = 12_000; c.readTimeout = 30_000
            if (c.responseCode == 200) c.inputStream else null
        }.getOrNull()
    }

    fun load(ctx: Context): Market? {
        cached?.let { return it }
        val app = ctx.applicationContext
        val parse = { t: String -> Market.parse(t) }
        val viaStore = runCatching { FleetData.get(app, Market.DATASET, own = true, parse = parse) }.getOrNull()?.takeIf { it.loaded }
        val got = viaStore ?: runCatching {
            FleetDataReader(WebSource(AssetData.read(app, QuotesStore.DECL)), FleetData.FileLkg(File(app.filesDir, "fleetdata-lkg-web"))).get(Market.DATASET, app.packageName, parse)
        }.getOrNull()?.takeIf { it.loaded }
        return got?.also { cached = it }
    }
}
