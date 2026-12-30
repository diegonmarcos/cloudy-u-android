package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.tools.Calendars
import java.text.DateFormat
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Month
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Currency
import java.util.Date
import java.util.Locale
import kotlinx.datetime.LocalDate

internal actual fun calcDateTime(atMs: Long, seconds: Boolean): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, if (seconds) DateFormat.MEDIUM else DateFormat.SHORT).format(Date(atMs))

internal actual fun calcSig6(x: Double): String = "%.6g".format(x)

internal actual fun calcFold(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

internal actual fun <T> calcLocked(lock: Any, block: () -> T): T = synchronized(lock, block)

internal actual fun calcResource(name: String): String =
    Nutrition::class.java.classLoader!!.getResourceAsStream(name)!!.use { String(it.readBytes(), Charsets.UTF_8) }

internal actual fun calcMonthName(month: Int): String = Month.of(month).getDisplayName(TextStyle.FULL, Locale.getDefault())

internal actual fun calcDayName(iso: Int, narrow: Boolean): String =
    DayOfWeek.of(iso).getDisplayName(if (narrow) TextStyle.NARROW else TextStyle.SHORT, Locale.getDefault())

internal actual fun calcFirstDayOfWeek(): Int = WeekFields.of(Locale.getDefault()).firstDayOfWeek.value

internal actual fun calcCountry(): String = Locale.getDefault().country

internal actual fun calcCurrencies(): List<Pair<String, String>> =
    Currency.getAvailableCurrencies().sortedBy { it.currencyCode }.map { it.currencyCode to it.getDisplayName(Locale.getDefault()) }

internal actual fun calcLocaleCurrency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("EUR")

/** From android.icu (an astronomical table no plain-JVM module carries); null if ICU refuses. */
internal actual fun calcChinese(d: LocalDate): Calendars.Chinese? = runCatching {
    val g = android.icu.util.GregorianCalendar(d.year, d.month.ordinal, d.day)
    val c = android.icu.util.ChineseCalendar().apply { timeInMillis = g.timeInMillis }
    Calendars.Chinese(c.get(android.icu.util.Calendar.YEAR), c.get(android.icu.util.Calendar.MONTH) + 1,
        c.get(android.icu.util.Calendar.IS_LEAP_MONTH) == 1, c.get(android.icu.util.Calendar.DAY_OF_MONTH))
}.getOrNull()

internal actual fun calcDecl(name: String): String = declText(
    when (name) {
        "sound" -> BuildConfig.SOUND_CONFIG_B64
        else -> error("no declaration $name")
    },
)
