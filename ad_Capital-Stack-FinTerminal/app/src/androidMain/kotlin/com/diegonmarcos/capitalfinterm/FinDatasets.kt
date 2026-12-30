package com.diegonmarcos.capitalfinterm

import android.content.Context
import com.diegonmarcos.capitalfinterm.ui.IndexHoldingsStore
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.superapp.fleetdata.DataSource
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.FleetDataReader
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun platformDatasets(ctx: FleetContext): FleetDatasets = AndroidDatasets(ctx.applicationContext)

private class PublishedSource(private val quotesJson: String) : DataSource {
    override fun open(authority: String, path: String): InputStream? = runCatching {
        val c = URL(IndexHoldingsStore.publishedUrl(quotesJson, path) ?: return@runCatching null).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = 30_000
        if (c.responseCode == 200) c.inputStream else null
    }.getOrNull()
}

private class AndroidDatasets(private val app: Context) : FleetDatasets {
    override suspend fun <T> own(dataset: String, parse: (String) -> T, usable: (T) -> Boolean): T? = withContext(Dispatchers.IO) {
        val viaStore = runCatching { FleetData.get(app, dataset, own = true, parse = parse) }.getOrNull()?.takeIf(usable)
        viaStore ?: runCatching {
            FleetDataReader(PublishedSource(AssetData.read(app, QuotesStore.DECL)), FleetData.FileLkg(File(app.filesDir, "fleetdata-lkg-web"))).get(dataset, app.packageName, parse)
        }.getOrNull()?.takeIf(usable)
    }
}
