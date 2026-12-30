package com.diegonmarcos.cloudagenda.data

import android.content.Context

/** The last synced vault rows with the shipped registry and declaration; with no rows, [state] says why. */
fun Structure.Companion.loadSynced(context: Context, state: VaultState = VaultState.LOADING): Structure = runCatching {
    fun read(n: String) = context.assets.open(n).bufferedReader().use { it.readText() }
    val rows = VaultSync.cached(context)
    parse(rows.ifBlank { "{}" }, read(OUTLINE), read(DECL), if (rows.isBlank()) state else VaultState.READY)
}.getOrDefault(EMPTY)
