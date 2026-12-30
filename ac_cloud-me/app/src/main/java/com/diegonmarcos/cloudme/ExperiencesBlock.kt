package com.diegonmarcos.cloudme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

/** Achieves > every tab on the phone: the shared [ExperiencesView] over this app's [LedgerStore] (StackScreen dispatches here through LedgerBlock). */
@Composable
fun ExperiencesBlock(o: JSONObject) {
    val ctx = LocalContext.current
    val block = remember(o) { parseJson(o.toString()) as kotlinx.serialization.json.JsonObject }
    ExperiencesView(block, LedgerHost({ LedgerStore.load(ctx, it) }, { store, d -> LedgerStore.save(ctx, store, d) }))
}
