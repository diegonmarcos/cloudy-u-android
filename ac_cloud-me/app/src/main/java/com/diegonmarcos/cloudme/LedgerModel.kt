package com.diegonmarcos.cloudme

import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The pure half of Buro and LLC's user data (ticket: Cloud Me restructure). Both sections keep what the owner types as
 * LEDGERS: named collections of flat records, declared by the page's `ledger` block in data/ui/<section>/<page>.json
 * (fields, labels, types). One store per section (SharedPreferences `buro_user` / `llc_user`, declared in
 * fleet-config.json so the backup and the new-phone migration carry them), one JSON string per store. Nothing here
 * is seeded: a collection nobody typed into is empty and the page says so.
 *
 * Money is text in the store and [BigDecimal] in arithmetic, so a sum of cents never drifts.
 */
/** The page's declaration and the stored text are read by commonMain (LedgerJson.kt); this is the org.json caller's door to it. */
fun LedgerDef.Companion.parse(o: JSONObject): LedgerDef = parse(parseJson(o.toString()) as kotlinx.serialization.json.JsonObject)

object LedgerModel {
    fun money(s: String?): BigDecimal? = s?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()

    fun isDate(s: String?): Boolean = LedgerRules.isDate(s)

    fun validate(def: LedgerDef, values: Rec): Map<String, String> = LedgerRules.validate(def, values)

    fun clean(def: LedgerDef, values: Rec): Rec = LedgerRules.clean(def, values)

    fun fmt(v: BigDecimal, currency: String): String = v.setScale(2, RoundingMode.HALF_UP).toPlainString() + (if (currency.isBlank()) "" else " $currency")
}
