package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetContext

/**
 * #1539 where the CB page reads its declarations and its numbers: the baked assets (cb-countries.json, cb-indicators.json, cb-snapshot.json) and, when the user refreshed
 * in the app, the cached refresh (newer than the baked snapshot). The refresh runs only when asked; nothing polls.
 */
object CbStore {
    const val COUNTRIES = "cb-countries.json"
    const val INDICATORS = "cb-indicators.json"
    const val SNAPSHOT = "cb-snapshot.json"

    fun decl(ctx: FleetContext): CbDecl = CbDecl.parse(platformAssetText(ctx, COUNTRIES), platformAssetText(ctx, INDICATORS))

    fun snapshot(ctx: FleetContext): CbSnapshot {
        val baked = CbSnapshot.parse(platformAssetText(ctx, SNAPSHOT))
        val cached = platformCbCached(ctx)?.let { runCatching { CbSnapshot.parse(it) }.getOrNull() }
        return if (cached != null && cached.generated >= baked.generated) cached else baked
    }

    /** Fetches every declared source now (blocking: call off the main thread), caches the answer and returns it. */
    suspend fun refresh(ctx: FleetContext, decl: CbDecl): CbSnapshot = platformCbRefresh(ctx, decl)
}
