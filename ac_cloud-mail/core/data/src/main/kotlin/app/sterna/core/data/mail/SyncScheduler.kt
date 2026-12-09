package app.sterna.core.data.mail

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #2064 step 6 (design B.5.4, B.5.5): what one pass of the Rust mail core does, chosen from the two axes of the link.
 *
 * The ORDER of the first fill (tree and Email baseline, the newest headers of every folder with the Inbox's newest bodies
 * right after the Inbox's, then resumable walks, the queryChanges verifier, bodies, raw messages) lives once, in the
 * core's `full` pass (mail-core-rs sync.rs), where it is tested against the fake JMAP server; its durable cursors are the
 * core's own (sync_state walk_position / walk_query_state / verified_ms, the bodies' fetched flag), so a kill at any point
 * resumes from what is stored and no second queue can disagree with the store. This scheduler sizes that pass:
 *
 * - CAPACITY (measured, [LinkClass]): header and body chunks inside the class range, the body value cap, how many newest
 *   headers and Inbox bodies come first, whether the verifier runs at all (never on a trickle).
 * - COST (declared, #2039 [PrefetchConditions]): no raw-message prefetch on a metered link (the core downloaded up to 30
 *   raw messages of up to 8 MB per mailbox per pass on any network), fewer bodies, the verifier weekly instead of daily;
 *   battery saver stops the fill of bodies.
 *
 * The stricter of the two wins. A pull-to-refresh on a weak link (TRICKLE, SLOW) of an account the core already holds is a
 * `delta` only: one round trip, the list untouched, the spinner ends with it. Every other pass is `full`.
 */
data class CorePassPlan(
    val mode: String,
    val queryPage: Int,
    val getChunk: Int,
    val headNewest: Int,
    val headBodies: Int,
    val bodyChunk: Int,
    val prefetchBodies: Int,
    val prefetchRaw: Int,
    val maxBodyBytes: Int,
    val verify: Boolean,
    val verifyAfterMs: Long,
)

object SyncScheduler {
    const val MODE_FULL = "full"
    const val MODE_DELTA = "delta"
    const val DAY_MS = 24L * 60 * 60 * 1000
    const val WEEK_MS = 7 * DAY_MS

    /** Bodies the core prefetches per mailbox on an unmetered link (the newest), for the reader to open offline. */
    const val PREFETCH_BODIES = RustMailEngine.PREFETCH_BODIES

    /**
     * The pass for [link] under [conditions]. [interactive]: a refresh the user is waiting on. [accountHeld]: the core
     * already has this account's baseline (a delta can answer). [serverBatch]: the session's maxObjectsInGet.
     * [link] null: never measured. Its requests start small (the SLOW sizes, design B.5.5), but nothing is taken away
     * for it: raw messages and the verifier stay as before #2064 until a measurement says the link is weak.
     */
    fun plan(
        conditions: PrefetchConditions,
        link: LinkClass?,
        interactive: Boolean,
        accountHeld: Boolean,
        serverBatch: Int,
    ): CorePassPlan {
        val batch = serverBatch.coerceIn(1, 200)
        val weak = link == LinkClass.TRICKLE || link == LinkClass.SLOW
        val sizes = link ?: LinkClass.SLOW
        val metered = !conditions.unmetered
        val saver = conditions.batterySaver
        val bodies = when {
            saver -> 0
            link == LinkClass.TRICKLE -> 5
            metered -> 10
            else -> PREFETCH_BODIES
        }
        return CorePassPlan(
            mode = if (interactive && accountHeld && weak) MODE_DELTA else MODE_FULL,
            queryPage = when (link) {
                LinkClass.TRICKLE -> 100
                LinkClass.SLOW -> 256
                else -> serverBatch.coerceIn(256, 1000)
            },
            getChunk = sizes.headerChunkMax.coerceAtMost(batch),
            headNewest = if (link == LinkClass.TRICKLE) 20 else 50,
            headBodies = when {
                bodies == 0 -> 0
                link == LinkClass.TRICKLE -> 10
                else -> 25
            },
            bodyChunk = sizes.bodyChunkMax.coerceAtMost(batch),
            prefetchBodies = bodies,
            // Raw messages (up to 8 MB each) only on an unmetered, capable link with no battery saver.
            prefetchRaw = if (metered || saver || weak) 0 else PREFETCH_BODIES,
            maxBodyBytes = when (link) {
                LinkClass.TRICKLE -> 32 * 1024
                LinkClass.SLOW -> 128 * 1024
                LinkClass.NORMAL -> 256 * 1024
                LinkClass.FAST -> 1024 * 1024
                null -> 256 * 1024
            },
            verify = link != LinkClass.TRICKLE,
            verifyAfterMs = if (metered) WEEK_MS else DAY_MS,
        )
    }

    /** #2064 step 8: the body value cap of the app's own body fetch on a weak link (null on NORMAL / FAST: whole bodies). */
    fun bodyValueCap(link: LinkClass): Int? = when (link) {
        LinkClass.TRICKLE -> 32 * 1024
        LinkClass.SLOW -> 128 * 1024
        else -> null
    }

    /** The core's SyncConfig JSON (mail-core-rs sync.rs, camelCase field names) for [plan]. */
    fun coreConfig(
        plan: CorePassPlan,
        localAccountId: String,
        jmapAccountId: String,
        properties: List<String>,
        budgetMs: Long?,
    ): JsonObject = buildJsonObject {
        put("account", localAccountId)
        put("jmapAccountId", jmapAccountId)
        putJsonArray("properties") { properties.forEach { add(it) } }
        put("mode", plan.mode)
        put("queryPage", plan.queryPage)
        put("getChunk", plan.getChunk)
        put("maxChanges", 500)
        put("headNewest", plan.headNewest)
        put("headBodies", plan.headBodies)
        put("bodyChunk", plan.bodyChunk)
        put("prefetchBodies", plan.prefetchBodies)
        put("prefetchRaw", plan.prefetchRaw)
        put("maxBodyBytes", plan.maxBodyBytes)
        put("verify", plan.verify)
        put("verifyAfterMs", plan.verifyAfterMs)
        if (budgetMs != null) put("budgetMs", budgetMs)
    }
}
