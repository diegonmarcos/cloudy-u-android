package com.diegonmarcos.cloudsuperintel

import java.io.File

/**
 * The on-disk cache of OpenRouter's model list and its refresh rule: [get] answers the cached list, fetching first when the cache is
 * older than [OpenRouterModels.MAX_AGE_MS] (or [force]d: the Refresh button); a failed fetch keeps the old cache. [fetch] is the
 * network door (the host passes libs:ai's public fetch, a test a fake); the clock is injected for the same reason.
 */
class OpenRouterStore(
    private val dir: File,
    private val fetch: (String) -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** #2217 A5 the URLs read in order (OpenRouterModels.sources: the gateway first); the first that parses to a model wins. */
    private val sources: List<String> = listOf(OpenRouterModels.URL),
) {
    private val body = File(dir, "openrouter-models.json")
    private val stamp = File(dir, "openrouter-models.at")

    /** The cached list, or null when none was ever stored (or it does not parse). */
    fun cached(): OrSnapshot? {
        if (!body.isFile || !stamp.isFile) return null
        val at = stamp.readText().trim().toLongOrNull() ?: return null
        val models = OpenRouterModels.parse(body.readText())
        return if (models.isEmpty()) null else OrSnapshot(models, at)
    }

    /** True when there is no cache, or it is older than the daily window (a clock set back counts as stale). */
    fun stale(): Boolean {
        val c = cached() ?: return true
        val age = clock() - c.at
        return age < 0 || age >= OpenRouterModels.MAX_AGE_MS
    }

    /**
     * One fetch now, from each of [sources] in order until one parses to at least one model (the gateway's list without its
     * local experts counts only when OpenRouter models remain); that list replaces the cache. Null = every source failed (the
     * old cache stays).
     */
    fun refresh(): OrSnapshot? {
        val (text, models) = sources.asSequence()
            .mapNotNull { url -> runCatching { fetch(url) }.getOrNull() }
            .map { it to OpenRouterModels.parse(it) }
            .firstOrNull { it.second.isNotEmpty() } ?: return null
        val now = clock()
        dir.mkdirs()
        // The body first, the stamp last: a half-written pair reads as the old stamp over a new body, which parses and is only refreshed sooner.
        body.writeText(text)
        stamp.writeText(now.toString())
        return OrSnapshot(models, now)
    }

    /** The list to show: refreshed when stale or [force]d, else the cache; a failed refresh falls back to the cache. */
    fun get(force: Boolean = false): OrSnapshot? = if (force || stale()) refresh() ?: cached() else cached()
}
