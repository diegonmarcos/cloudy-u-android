package com.diegonmarcos.superapp.fleetdata

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map

/**
 * #1562 THE COLD-START SEED (owner-approved design, 2026-12-14): a dataset a screen cannot be empty without (the launcher's navigation,
 * a catalogue an AI page draws from) keeps a minimal bundled SEED, and the SERVED dataset (Cloud Store / Cloud Account through
 * [FleetData], last-known-good behind it) always overrides it. The first run, offline, with no provider installed, shows the seed; the
 * moment a served copy exists it wins and every later read is the served one.
 *
 * The state is explicit so a screen can say what it shows ([Seeded.Seed] = "loading / showing the built-in default", [Seeded.Served] =
 * the served dataset, [Seeded.Empty] = neither exists). A served text that does not parse never replaces a seed that does: the caller's
 * parser is applied to the served text first and the seed is the fallback (a refused or corrupt served copy is not a crash and not an
 * empty screen).
 *
 * CODE ONLY: this object carries no data. The seed is the app's (or lib's) own asset, a byte copy of data/fleet pinned by a parity test
 * (the guard's seed_allowlist names it with its reason); the served file lives in data/fleet.
 */
sealed interface Seeded<out T> {
    val value: T?
    data class Served<T>(override val value: T) : Seeded<T>
    data class Seed<T>(override val value: T) : Seeded<T>
    object Empty : Seeded<Nothing> { override val value: Nothing? = null }
    val isServed: Boolean get() = this is Served
}

object ServedDecl {
    /** Pure: the served value when there is one, else the seed, else [Seeded.Empty]. */
    fun <T> resolve(served: T?, seed: T?): Seeded<T> = when {
        served != null -> Seeded.Served(served)
        seed != null -> Seeded.Seed(seed)
        else -> Seeded.Empty
    }

    /** The seed text of a bundled asset ("" read errors and a missing asset are null, never a throw). */
    fun seedText(ctx: Context, assetPath: String): String? =
        runCatching { ctx.applicationContext.assets.open(assetPath).bufferedReader().use { it.readText() } }.getOrNull()

    /** One blocking read: the served dataset parsed, else the seed parsed. [own] as in [FleetData.get]. */
    fun <T> get(ctx: Context, dataset: String, seedAsset: String, own: Boolean = false, parse: (String) -> T): Seeded<T> =
        resolve(
            runCatching { FleetData.get(ctx, dataset, own, parse) }.getOrNull(),
            seedText(ctx, seedAsset)?.let { t -> runCatching { parse(t) }.getOrNull() },
        )

    /**
     * The loading state as a flow: the seed FIRST (so the screen draws at once, async loading state = [Seeded.Seed]), then the served value
     * whenever the owning provider announces one (and again on each update). Collect it off the main thread's critical path (flowOn IO).
     */
    fun <T> observe(ctx: Context, dataset: String, seedAsset: String, own: Boolean = false, parse: (String) -> T): Flow<Seeded<T>> {
        val seed = seedText(ctx, seedAsset)?.let { t -> runCatching { parse(t) }.getOrNull() }
        return flow {
            if (seed != null) emit(Seeded.Seed(seed) as Seeded<T>) else emit(Seeded.Empty)
            FleetData.observe(ctx, dataset, own, parse).map { served -> resolve(served, seed) }.collect { emit(it) }
        }.flowOn(Dispatchers.IO)
    }
}
