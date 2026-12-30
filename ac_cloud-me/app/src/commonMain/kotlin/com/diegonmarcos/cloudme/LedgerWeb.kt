package com.diegonmarcos.cloudme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** A browser keeps no photo files: every row shows its category glyph and the form says where photos are picked. */
private object NoPhotos : LedgerPhotos {
    override fun load(path: String): ImageBitmap? = null
    @Composable override fun picker(onPicked: (String) -> Unit): (() -> Unit)? = null
}

/** A ledger block in the browser: this browser's stores; for Inventory the other pages' ledgers are read from beside the app. */
@Composable
internal fun WebLedger(platform: AppPlatform, block: JsonObject, inventoryPages: List<String>) {
    val inventory = block.str("store") == INVENTORY_STORE
    var defs by remember(block) { mutableStateOf(if (inventory) null else emptyList<LedgerDef>()) }
    LaunchedEffect(block) {
        if (inventory) defs = inventoryPages.flatMap { page ->
            val r = platform.http.send(FleetRequest("ui/inventory/$page.json"))
            if (!r.ok) emptyList()
            else (parseJson(r.body) as JsonArray).filterIsInstance<JsonObject>().filter { it.str("kind") == "ledger" }
                .flatMap { b -> b.objs("ledgers").map { LedgerDef.parse(it) } }
        }
    }
    val ready = defs ?: return
    val host = remember(block, ready) { LedgerPageHost(webLedgers(platform), { FleetDate.now().toString() }, ready, NoPhotos) }
    LedgerView(block, host)
}

internal const val INVENTORY_STORE = "inventory_user"

/** The ledgers of the browser: the same stored text as the phone's stores, in this browser's local storage. */
internal fun webLedgers(platform: AppPlatform) = LedgerHost(
    load = { LedgerData.fromJson(platform.kv(it).getString("data")) },
    save = { store, d -> platform.kv(store).putString("data", d.toJson()) },
)
