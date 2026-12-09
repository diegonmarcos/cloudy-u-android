package com.diegonmarcos.superapp.notificationcenter

import android.content.Context
import android.content.SharedPreferences
import android.location.Address
import android.location.Geocoder
import android.os.Build
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * lat/lon -> the CITY NAME for the Weather badge (and the notification title that reads it). Locality, then
 * subAdminArea, adminArea, countryName; if the geocoder has nothing, a short "lat, lon" (2 decimals, never a bare
 * number). The answer is cached per ~0.05 degree cell so a tick does not re-geocode.
 */
object PlaceName {

    /** Pure: the first non-blank of locality / subAdminArea / adminArea / countryName. */
    fun pick(locality: String?, subAdmin: String?, admin: String?, country: String?): String? =
        listOf(locality, subAdmin, admin, country).firstOrNull { !it.isNullOrBlank() }?.trim()

    fun coords(lat: Double, lon: Double): String = String.format(Locale.US, "%.2f, %.2f", lat, lon)

    /** A "lat, lon" fallback (or a bare number, as an older build stored) is not a city. */
    fun isCoords(s: String): Boolean = Regex("^-?\\d+(\\.\\d+)?(\\s*,\\s*-?\\d+(\\.\\d+)?)?$").matches(s.trim())

    /** Cache cell key. */
    fun cell(lat: Double, lon: Double): String = String.format(Locale.US, "%.2f,%.2f", Math.round(lat * 20) / 20.0, Math.round(lon * 20) / 20.0)

    interface Source { fun lookup(lat: Double, lon: Double): String? }
    interface Cache { fun get(cell: String): String?; fun put(cell: String, city: String) }

    /** Pure: cached city, else the source's, else the coordinates fallback. Only a real city is cached. */
    fun resolve(lat: Double, lon: Double, source: Source, cache: Cache): String {
        val cell = cell(lat, lon)
        cache.get(cell)?.let { return it }
        val city = runCatching { source.lookup(lat, lon) }.getOrNull()?.takeIf { it.isNotBlank() && !isCoords(it) }
        if (city != null) { cache.put(cell, city); return city }
        return coords(lat, lon)
    }

    fun resolve(ctx: Context, lat: Double, lon: Double): String =
        resolve(lat, lon, AndroidSource(ctx), PrefsCache(ctx))

    /**
     * #2053 the COUNTRY of a position (Notify > Boards > Weather's Summary title): the geocoder's countryName, cached per the
     * same ~0.05 degree cell in its own store; null when the geocoder has none (the title then says so, nothing is guessed).
     */
    fun country(lat: Double, lon: Double, source: Source, cache: Cache): String? {
        val cell = cell(lat, lon)
        cache.get(cell)?.let { return it }
        val c = runCatching { source.lookup(lat, lon) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() && !isCoords(it) } ?: return null
        cache.put(cell, c)
        return c
    }

    fun country(ctx: Context, lat: Double, lon: Double): String? =
        country(lat, lon, CountrySource(ctx), PrefsCache.country(ctx))

    /**
     * The two caches are two declared stores (fleet-config.json): each is opened by its own named constant, so the fleet config
     * guard reads which store a call keeps (#1477: a default parameter carried the name, and the guard could not see it).
     */
    class PrefsCache(private val p: SharedPreferences) : Cache {
        constructor(ctx: Context) : this(ctx.applicationContext.getSharedPreferences(PLACE_PREFS, Context.MODE_PRIVATE))
        override fun get(cell: String): String? = p.getString(cell, null)
        override fun put(cell: String, city: String) { p.edit().putString(cell, city).apply() }

        companion object {
            const val PLACE_PREFS = "weather_place_cache"
            const val COUNTRY_PREFS = "weather_country_cache"

            /** #2053 the country names, beside the place names, in their own store. */
            fun country(ctx: Context): PrefsCache = PrefsCache(ctx.applicationContext.getSharedPreferences(COUNTRY_PREFS, Context.MODE_PRIVATE))
        }
    }

    /** #2053 the geocoder's country name for a position (same request as [AndroidSource], another field of the answer). */
    class CountrySource(private val ctx: Context) : Source {
        override fun lookup(lat: Double, lon: Double): String? = address(ctx, lat, lon)?.countryName
    }

    /** One reverse-geocoder answer for a position, or null (no geocoder, no answer within 8 s). */
    fun address(ctx: Context, lat: Double, lon: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val g = Geocoder(ctx, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= 33) {
            val out = arrayOfNulls<Address>(1)
            val latch = CountDownLatch(1)
            g.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) { out[0] = addresses.firstOrNull(); latch.countDown() }
                override fun onError(errorMessage: String?) { latch.countDown() }
            })
            latch.await(8, TimeUnit.SECONDS)
            out[0]
        } else {
            @Suppress("DEPRECATION") g.getFromLocation(lat, lon, 1)?.firstOrNull()
        }
    }

    class AndroidSource(private val ctx: Context) : Source {
        override fun lookup(lat: Double, lon: Double): String? {
            if (!Geocoder.isPresent()) return null
            val g = Geocoder(ctx, Locale.getDefault())
            val a: Address? = if (Build.VERSION.SDK_INT >= 33) {
                val out = arrayOfNulls<Address>(1)
                val latch = CountDownLatch(1)
                g.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) { out[0] = addresses.firstOrNull(); latch.countDown() }
                    override fun onError(errorMessage: String?) { latch.countDown() }
                })
                latch.await(8, TimeUnit.SECONDS)
                out[0]
            } else {
                @Suppress("DEPRECATION") g.getFromLocation(lat, lon, 1)?.firstOrNull()
            }
            return a?.let { pick(it.locality, it.subAdminArea, it.adminArea, it.countryName) }
        }
    }
}
