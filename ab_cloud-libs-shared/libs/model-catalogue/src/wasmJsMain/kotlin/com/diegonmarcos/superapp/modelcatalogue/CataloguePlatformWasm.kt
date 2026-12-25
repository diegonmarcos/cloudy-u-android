package com.diegonmarcos.superapp.modelcatalogue

import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.KvStore
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/* #2367 the browser twins of src/main/kotlin/.../CataloguePlatformAndroid.kt, and the browser's price cache. */

internal fun platformFixed2(x: Double): String = FleetFmt.fixed(x, 2)

/** [x] to three significant figures, trailing zeros dropped (only asked for 0 < x < 1). */
internal fun platformThreeFigures(x: Double): String {
    val decimals = (2 - floor(log10(x))).toInt()
    val scaled = floor(x * 10.0.pow(decimals) + 0.5) / 10.0.pow(decimals)
    return FleetFmt.fixed(scaled, decimals).trimEnd('0').trimEnd('.')
}

internal fun platformUtcDay(atMs: Long): String = FleetDate.ofEpochDay(atMs.floorDiv(86_400_000L)).toString()

/** [CatalogueStore] over the platform's key/value store (FileCatalogueStore's browser equal): "at" and the body under one key each. */
class KvCatalogueStore(private val kv: KvStore) : CatalogueStore {
    override fun put(key: String, body: String, at: Long) { kv.putString("$key.body", body); kv.putLong("$key.at", at) }

    override fun get(key: String): CatalogueStore.Entry? = kv.getString("$key.body")?.let { CatalogueStore.Entry(it, kv.getLong("$key.at", 0L)) }
}
