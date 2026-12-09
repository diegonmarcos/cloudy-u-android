package app.sterna.core.data.mail

/**
 * #2064 step 4 (design B.5.5): the CAPACITY axis of a link, measured, beside the declared COST axis of #2039 (metered).
 * A slow unmetered Wi-Fi is a weak link too. Each request reports its bytes and time; [LinkMeter] keeps an EWMA of
 * throughput and round trip per network and names its [LinkClass]; [AdaptiveChunk] sizes the next request inside the
 * class range so it finishes (AIMD: +25 % after a request under 4 s, halve after a timeout or connection error, wait
 * min(30 s * 2^failures, 15 min) with jitter). An unknown network starts as SLOW with the smallest chunk.
 */
enum class LinkClass(
    /** Lowest throughput (bytes/s) of the class. */
    val minBytesPerSec: Double,
    val concurrency: Int,
    val bodyChunkMin: Int,
    val bodyChunkMax: Int,
    val headerChunkMin: Int,
    val headerChunkMax: Int,
) {
    TRICKLE(0.0, 1, 1, 3, 5, 20),
    SLOW(16.0 * 1024, 1, 3, 10, 20, 50),
    NORMAL(128.0 * 1024, 2, 10, 25, 50, 100),
    FAST(1024.0 * 1024, 2, 25, 25, 100, 1000);

    companion object {
        /** The class of a measured throughput; null (never measured) = SLOW. */
        fun of(bytesPerSec: Double?): LinkClass = when {
            bytesPerSec == null -> SLOW
            bytesPerSec >= FAST.minBytesPerSec -> FAST
            bytesPerSec >= NORMAL.minBytesPerSec -> NORMAL
            bytesPerSec >= SLOW.minBytesPerSec -> SLOW
            else -> TRICKLE
        }
    }
}

/** One network's measurements (design B.3 `link_stats`). No network name: [LinkMeter] keys by a transport class. */
data class LinkStats(val ewmaBytesPerSec: Double?, val ewmaRttMs: Double?, val failuresInRow: Int, val updatedMs: Long)

/** Where [LinkStats] live between runs (sterna.db `link_stats` in the app; memory in tests). */
interface LinkStatsStore {
    fun load(networkKey: String): LinkStats?
    fun save(networkKey: String, stats: LinkStats)
}

class LinkMeter(private val store: LinkStatsStore? = null, private val now: () -> Long = System::currentTimeMillis) {
    private val memory = java.util.concurrent.ConcurrentHashMap<String, LinkStats>()
    private val chunks = java.util.concurrent.ConcurrentHashMap<String, AdaptiveChunk>()

    fun stats(networkKey: String): LinkStats? =
        memory[networkKey] ?: runCatching { store?.load(networkKey) }.getOrNull()?.also { memory[networkKey] = it }

    fun classOf(networkKey: String): LinkClass = LinkClass.of(stats(networkKey)?.ewmaBytesPerSec)

    /** A request that finished: [bytes] in [elapsedMs]. Tiny answers (< 4 KB) say nothing about throughput, only RTT. */
    fun success(networkKey: String, bytes: Long, elapsedMs: Long) {
        val old = stats(networkKey)
        val ms = elapsedMs.coerceAtLeast(1)
        val bps = if (bytes >= MIN_SAMPLE_BYTES) bytes * 1000.0 / ms else null
        val next = LinkStats(
            ewmaBytesPerSec = when {
                bps == null -> old?.ewmaBytesPerSec
                old?.ewmaBytesPerSec == null -> bps
                else -> ALPHA * bps + (1 - ALPHA) * old.ewmaBytesPerSec
            },
            ewmaRttMs = if (old?.ewmaRttMs == null) ms.toDouble() else ALPHA * ms + (1 - ALPHA) * old.ewmaRttMs,
            failuresInRow = 0,
            updatedMs = now(),
        )
        put(networkKey, next)
    }

    /** A request that timed out or lost its connection. [bytes] that did arrive still count toward throughput. */
    fun failure(networkKey: String, bytes: Long = 0, elapsedMs: Long = 0) {
        val old = stats(networkKey)
        val bps = if (bytes >= MIN_SAMPLE_BYTES && elapsedMs > 0) bytes * 1000.0 / elapsedMs else null
        put(
            networkKey,
            LinkStats(
                ewmaBytesPerSec = when {
                    bps == null -> old?.ewmaBytesPerSec
                    old?.ewmaBytesPerSec == null -> bps
                    else -> ALPHA * bps + (1 - ALPHA) * old.ewmaBytesPerSec
                },
                ewmaRttMs = old?.ewmaRttMs,
                failuresInRow = (old?.failuresInRow ?: 0) + 1,
                updatedMs = now(),
            ),
        )
    }

    private fun put(key: String, s: LinkStats) {
        memory[key] = s
        runCatching { store?.save(key, s) }
    }

    /** The body chunk controller of [networkKey], kept across runs of this process, bounded by the server's [serverMax]. */
    fun bodyChunk(networkKey: String, serverMax: Int): AdaptiveChunk =
        chunks.getOrPut("body:$networkKey") { AdaptiveChunk({ classOf(networkKey) }, serverMax, now) }.also { it.serverMax = serverMax }

    companion object {
        const val ALPHA = 0.3
        const val MIN_SAMPLE_BYTES = 4L * 1024
    }
}

/**
 * The AIMD size of the next body request, inside the current [LinkClass]'s range and never above the server's
 * `maxObjectsInGet`. Starts at the class minimum. Thread-safe: concurrent workers share it.
 */
class AdaptiveChunk(
    private val linkClass: () -> LinkClass,
    @Volatile var serverMax: Int,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: java.util.Random = java.util.Random(),
) {
    private var size: Int = -1
    private var failures = 0
    private var notBeforeMs = 0L

    @Synchronized fun size(): Int {
        val c = linkClass()
        if (size < 0) size = c.bodyChunkMin
        size = size.coerceIn(1, cap(c))
        return size
    }

    private fun cap(c: LinkClass) = c.bodyChunkMax.coerceAtMost(serverMax.coerceAtLeast(1))

    /** How long to wait before the next request (0 = go). */
    @Synchronized fun waitMs(): Long = (notBeforeMs - now()).coerceAtLeast(0)

    /** A request of the current size finished in [elapsedMs]: under 4 s grows the next one by 25 %. */
    @Synchronized fun onSuccess(elapsedMs: Long) {
        failures = 0
        notBeforeMs = 0
        val c = linkClass()
        val cur = size()
        if (elapsedMs < GROW_BELOW_MS) size = kotlin.math.ceil(cur * 1.25).toInt().coerceAtMost(cap(c))
    }

    /** A timeout or a lost connection: halve (floor 1, below the class minimum if need be) and back off. */
    @Synchronized fun onFailure() {
        val cur = if (size < 0) linkClass().bodyChunkMin else size
        size = (cur / 2).coerceAtLeast(1)
        failures++
        val base = (BACKOFF_BASE_MS shl (failures - 1).coerceIn(0, 20)).coerceAtMost(BACKOFF_MAX_MS)
        notBeforeMs = now() + base + (random.nextDouble() * base * 0.2).toLong()
    }

    /** The current size without the class clamp (tests and logs). */
    @Synchronized fun current(): Int = if (size < 0) linkClass().bodyChunkMin else size

    companion object {
        const val GROW_BELOW_MS = 4_000L
        const val BACKOFF_BASE_MS = 30_000L
        const val BACKOFF_MAX_MS = 15L * 60 * 1000
    }
}
