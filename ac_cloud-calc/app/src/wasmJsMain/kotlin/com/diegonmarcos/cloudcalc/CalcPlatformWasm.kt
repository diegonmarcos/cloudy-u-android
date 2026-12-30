package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.tools.Calendars
import kotlinx.datetime.LocalDate

@JsFun("(t, s) => new Date(t).toLocaleString(undefined, { dateStyle: 'short', timeStyle: s ? 'medium' : 'short' })")
private external fun jsDateTime(atMs: Double, seconds: Boolean): String

@JsFun("(x) => x.toPrecision(6)")
private external fun jsSig6(x: Double): String

@JsFun("(s) => s.normalize('NFD').replace(/\\p{Mn}+/gu, '').toLowerCase()")
private external fun jsFold(s: String): String

internal actual fun calcDateTime(atMs: Long, seconds: Boolean): String = jsDateTime(atMs.toDouble(), seconds)
internal actual fun calcSig6(x: Double): String = jsSig6(x)
internal actual fun calcFold(s: String): String = jsFold(s)
internal actual fun <T> calcLocked(lock: Any, block: () -> T): T = block()

@JsFun("(m) => new Intl.DateTimeFormat(undefined, { month: 'long', timeZone: 'UTC' }).format(new Date(Date.UTC(2024, m - 1, 15)))")
private external fun jsMonthName(month: Int): String

// 2024-01-01 is a Monday, so day `iso` of January 2024 is the ISO weekday `iso`
@JsFun("(d, n) => new Intl.DateTimeFormat(undefined, { weekday: n ? 'narrow' : 'short', timeZone: 'UTC' }).format(new Date(Date.UTC(2024, 0, d)))")
private external fun jsDayName(iso: Int, narrow: Boolean): String

@JsFun("() => { const l = new Intl.Locale(navigator.language); const w = l.getWeekInfo ? l.getWeekInfo() : l.weekInfo; return w ? w.firstDay : 1; }")
private external fun jsFirstDay(): Int

@JsFun("() => new Intl.Locale(navigator.language).region || ''")
private external fun jsCountry(): String

@JsFun("() => { const n = new Intl.DisplayNames(undefined, { type: 'currency' }); return Intl.supportedValuesOf('currency').map(c => c + '\\t' + n.of(c)).join('\\n'); }")
private external fun jsCurrencies(): String

// a browser names no locale currency: the one of the language's region, for the regions below
@JsFun("() => ({ US: 'USD', GB: 'GBP', BR: 'BRL', IN: 'INR', JP: 'JPY', CN: 'CNY', CH: 'CHF', CA: 'CAD', AU: 'AUD', MX: 'MXN', SE: 'SEK', NO: 'NOK', DK: 'DKK', PL: 'PLN' })[new Intl.Locale(navigator.language).region] || 'EUR'")
private external fun jsLocaleCurrency(): String

@JsFun("(y, m, d) => { try { const p = new Intl.DateTimeFormat('en-u-ca-chinese', { year: 'numeric', month: 'numeric', day: 'numeric', timeZone: 'UTC' }).formatToParts(new Date(Date.UTC(y, m - 1, d, 12))); const v = (t) => (p.find(x => x.type === t) || {}).value; return v('relatedYear') && v('month') && v('day') ? v('relatedYear') + ' ' + v('month') + ' ' + v('day') : ''; } catch (e) { return ''; } }")
private external fun jsChinese(year: Int, month: Int, day: Int): String

internal actual fun calcResource(name: String): String = webResources.getValue(name)
internal actual fun calcMonthName(month: Int): String = jsMonthName(month)
internal actual fun calcDayName(iso: Int, narrow: Boolean): String = jsDayName(iso, narrow)
internal actual fun calcFirstDayOfWeek(): Int = jsFirstDay()
internal actual fun calcCountry(): String = jsCountry()
internal actual fun calcCurrencies(): List<Pair<String, String>> = jsCurrencies().split('\n').map { it.substringBefore('\t') to it.substringAfter('\t') }
internal actual fun calcLocaleCurrency(): String = jsLocaleCurrency()

internal actual fun calcChinese(d: LocalDate): Calendars.Chinese? {
    val parts = jsChinese(d.year, d.month.ordinal + 1, d.day).split(' ')
    if (parts.size != 3) return null
    // the related Gregorian year 1984 opened a sexagenary cycle; a leap month reads "5bis"
    val cycleYear = (parts[0].toInt() - 1984).mod(60) + 1
    return Calendars.Chinese(cycleYear, parts[1].takeWhile { it.isDigit() }.toInt(), parts[1].any { !it.isDigit() }, parts[2].toInt())
}

internal actual fun calcDecl(name: String): String = webDocs.getValue(name)
