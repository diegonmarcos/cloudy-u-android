package com.diegonmarcos.superapp.wallet

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.diegonmarcos.superapp.fleetdata.FleetData

@Volatile private var cached: QrcodesContact? = null
@Volatile private var missAt = 0L

/** The served manifest text, or null while Cloud Account has not served it (not signed in, not installed, nothing synced yet): a loading state, never a crash. BLOCKS: a local file read; call off the main thread when you can. */
fun QrcodesData.manifestText(ctx: Context): String? = runCatching { FleetData.get(ctx, DATASET) { it } }.getOrNull()

/**
 * Read + cache the contact block once served. Null while not served (callers already treat null as "no contact yet"). A miss is not retried
 * for 2 s, so a recomposing card does not hit the provider on every frame; [live] picks the dataset up the moment Cloud Account serves it.
 */
fun QrcodesData.contact(ctx: Context): QrcodesContact? {
    cached?.let { return it }
    if (System.currentTimeMillis() - missAt < 2_000L) return null
    return manifestText(ctx)?.let(::parse)?.also { cached = it } ?: run { missAt = System.currentTimeMillis(); null }
}

/** The async loading state: the contact now (null = not served yet), then again whenever Cloud Account serves or updates the dataset. */
@Composable
fun QrcodesData.live(ctx: Context): State<QrcodesContact?> = produceState(contact(ctx), ctx) {
    FleetData.observe(ctx, DATASET) { parse(it) }.collect { c -> if (c != null) { cached = c; value = c } }
}
