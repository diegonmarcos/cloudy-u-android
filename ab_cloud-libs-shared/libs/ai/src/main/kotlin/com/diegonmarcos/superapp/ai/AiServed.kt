package com.diegonmarcos.superapp.ai

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.Seeded
import com.diegonmarcos.superapp.fleetdata.ServedDecl
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map

/**
 * #1562 the shared AI declarations are SERVED datasets of Cloud Store (shared/ai-design, ai-tasks, ai-catalogue, model-tabs,
 * models-snapshot: data/fleet/<name>.json), read through libs:fleet-data-client with the last-known-good copy behind them. The asset of the
 * same name is the COLD-START SEED (owner-approved design 2026-12-14): a byte copy of the served file, always in the lib so the first run, offline
 * and a phone with no Cloud Store show the same AI pages; the served dataset ALWAYS wins once it exists, and a served copy this build cannot
 * parse never replaces a seed that parses (it is a refused update, not a crash and not an empty page). AiServedSeedTest pins every seed to its
 * served file; the guard names the five seeds in seed_allowlist.
 */
actual object AiServed {
    actual const val DESIGN = "ai-design"
    actual const val TASKS = "ai-tasks"
    actual const val CATALOGUE = "ai-catalogue"
    actual const val TABS = "model-tabs"
    actual const val SNAPSHOT = "models-snapshot"

    /** dataset -> the bundled seed asset (the same path the lib and Cloud Code's resolver have always read). */
    actual val SEED: Map<String, String> = mapOf(
        DESIGN to "ai/ai-design.json", TASKS to "ai/ai-tasks.json", CATALOGUE to "ai/ai-catalogue.json",
        TABS to "ai/model-tabs.json", SNAPSHOT to "ai/models-snapshot.json",
    )

    /** The dataset now: served and parsed, else the seed parsed. Never throws on a bad served copy; throws only if the seed itself is broken (a build error a test catches). */
    fun <T> state(ctx: Context, dataset: String, parse: (String) -> T): Seeded<T> = ServedDecl.get(ctx, dataset, SEED.getValue(dataset), own = false, parse = parse)

    actual fun <T> value(ctx: Context, dataset: String, parse: (String) -> T): T =
        state(ctx, dataset, parse).value ?: error("the seed of $dataset (${SEED[dataset]}) is missing or does not parse")

    /** The loading state as a flow: the seed first, then the served dataset on every update; a page collects this to show "built-in" until the served one lands. */
    fun <T> observe(ctx: Context, dataset: String, parse: (String) -> T): Flow<Seeded<T>> = ServedDecl.observe(ctx, dataset, SEED.getValue(dataset), own = false, parse = parse)

    /** Fires when any of the five served datasets changes (a page that holds a parsed copy re-reads). */
    fun changes(ctx: Context): Flow<Unit> = merge(*SEED.keys.map { ds -> FleetData.observe(ctx, ds) { it }.map { } }.toTypedArray())

    @Volatile private var observer: ContentObserver? = null

    /**
     * Registers ONCE per process a content observer on the five served URIs that drops [AiDesign]'s parsed copy when Cloud Store syncs one, so the next
     * [AiDesign.load] reads the served dataset instead of the cold-start seed it parsed first. The reference is held here so it is not collected.
     */
    actual fun watch(ctx: Context) {
        if (observer != null) return
        synchronized(this) {
            if (observer != null) return
            val app = ctx.applicationContext
            val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { AiDesign.invalidate() }
            }
            SEED.keys.forEach { ds -> runCatching { app.contentResolver.registerContentObserver(Uri.parse(FleetDataRouting.uri(ds, null)), false, obs) } }
            observer = obs
        }
    }

    /**
     * The async loading state of a screen: the value NOW (the served dataset's last-known-good, else the seed: the screen draws at once, never blank),
     * then the served one whenever Cloud Store syncs it. [load] runs off the main thread after an update; a [load] that throws keeps the value on screen.
     */
    @Composable
    actual fun <T> rememberLive(ctx: Context, initial: () -> T, load: () -> T): State<T> {
        val first = remember { initial() }
        return produceState(first, ctx) {
            changes(ctx).collect {
                AiDesign.invalidate()
                runCatching { withContext(Dispatchers.IO) { load() } }.onSuccess { value = it }
            }
        }
    }
}
