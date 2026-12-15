package com.diegonmarcos.cloudcalc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import java.util.Currency
import java.util.Locale

/**
 * #2120 Finance > Exchange: the source currency from where the phone is. Cloud Calc asks for the location permission itself; the
 * country comes from the last known fix (reverse-geocoded), then from the network or SIM country, and the currency from the country.
 */
object ExchangeGeo {
    val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

    fun granted(ctx: Context): Boolean = PERMISSIONS.any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    /** The ISO 4217 code of an ISO 3166 [country] ("BR" gives "BRL"), or null when the country has no single currency. */
    fun currencyForCountry(country: String?): String? {
        val c = country?.trim()?.uppercase().orEmpty()
        if (c.length != 2) return null
        return runCatching { Currency.getInstance(Locale("", c)).currencyCode }.getOrNull()
    }

    /** The two-letter country the phone is in, or null; blocking (a geocoder call), so call it off the main thread. */
    @Suppress("DEPRECATION", "MissingPermission")
    fun country(ctx: Context): String? {
        if (!granted(ctx)) return null
        val fix = runCatching {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull(Location::getTime)
        }.getOrNull()
        val byFix = fix?.let { f ->
            runCatching { if (Geocoder.isPresent()) Geocoder(ctx, Locale.ROOT).getFromLocation(f.latitude, f.longitude, 1)?.firstOrNull()?.countryCode else null }.getOrNull()
        }
        if (!byFix.isNullOrBlank()) return byFix
        val tm = runCatching { ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager }.getOrNull()
        return listOf(tm?.networkCountryIso, tm?.simCountryIso).firstOrNull { !it.isNullOrBlank() }
    }

    /** [country] resolved to a currency, used by the screen. */
    fun currency(ctx: Context): String? = currencyForCountry(country(ctx))
}
