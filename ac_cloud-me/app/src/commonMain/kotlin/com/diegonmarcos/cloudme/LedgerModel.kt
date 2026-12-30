package com.diegonmarcos.cloudme

import com.diegonmarcos.fleet.platform.FleetBig

/**
 * The pure half of Buro and LLC's user data (ticket: Cloud Me restructure). Both sections keep what the owner types as
 * LEDGERS: named collections of flat records, declared by the page's `ledger` block in data/ui/<section>/<page>.json
 * (fields, labels, types). One store per section (SharedPreferences `buro_user` / `llc_user`, declared in
 * fleet-config.json so the backup and the new-phone migration carry them; this browser's storage on the web), one JSON
 * string per store. Nothing here is seeded: a collection nobody typed into is empty and the page says so.
 *
 * Money is text in the store and [FleetBig] (an exact decimal on both targets) in arithmetic, so a sum of cents never drifts.
 */
object LedgerModel {
    fun money(s: String?): FleetBig? = s?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.let { runCatching { FleetBig.of(it) }.getOrNull() }

    fun isDate(s: String?): Boolean = LedgerRules.isDate(s)

    fun validate(def: LedgerDef, values: Rec): Map<String, String> = LedgerRules.validate(def, values)

    fun clean(def: LedgerDef, values: Rec): Rec = LedgerRules.clean(def, values)

    fun fmt(v: FleetBig, currency: String): String = v.setScale(2).toString() + (if (currency.isBlank()) "" else " $currency")
}
