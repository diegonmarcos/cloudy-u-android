package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.tools.Calendars
import kotlinx.datetime.LocalDate

/** The device's short date and time of [atMs], with seconds when [seconds]. */
internal expect fun calcDateTime(atMs: Long, seconds: Boolean): String

/** [x] at 6 significant digits, as C's %.6g writes it. */
internal expect fun calcSig6(x: Double): String

/** [s] lower-cased with accents and diacritics removed, for search. */
internal expect fun calcFold(s: String): String

/** build.json's top-level block [name], as the build bakes it (BuildConfig on the APK, the web documents). */
internal expect fun calcDecl(name: String): String

/** The bundled data file [name] (nutrition.json), the same file in the APK and the web build. */
internal expect fun calcResource(name: String): String

/** The locale's name of [month] (1..12), in full. */
internal expect fun calcMonthName(month: Int): String

/** The locale's name of the ISO weekday [iso] (Monday = 1), one letter when [narrow], else abbreviated. */
internal expect fun calcDayName(iso: Int, narrow: Boolean): String

/** The ISO weekday the locale's week starts on. */
internal expect fun calcFirstDayOfWeek(): Int

/** The locale's country code, "" when it names none. */
internal expect fun calcCountry(): String

/** The device's ISO 4217 currencies as code to name, by code. */
internal expect fun calcCurrencies(): List<Pair<String, String>>

/** The locale's currency, EUR when it names none. */
internal expect fun calcLocaleCurrency(): String

/** [d] in the Chinese lunisolar calendar, null where the device cannot say. */
internal expect fun calcChinese(d: LocalDate): Calendars.Chinese?

/** [block] while holding [lock] (the browser has one thread). */
internal expect fun <T> calcLocked(lock: Any, block: () -> T): T
