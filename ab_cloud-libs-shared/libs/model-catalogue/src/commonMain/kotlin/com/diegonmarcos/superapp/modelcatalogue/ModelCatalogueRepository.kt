package com.diegonmarcos.superapp.modelcatalogue

import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue.Catalogue
import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue.Price
import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue.PriceUnit
import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue.Source
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The catalogue's prices: read live from OpenRouter at most once every [Catalogue.refreshHours],
 * kept in [cache] (filesDir, so it survives offline), and the bundled snapshot when nothing was ever
 * fetched. A failed refresh never loses what is on screen: the last stored prices stay, marked stale.
 * The network and the disk are the host's ([CatalogueFetch], [CatalogueStore]): Cloud Search hands
 * it its one network door, Cloud Code its Cordova plugin's (#shared since the Cloud Code chat).
 *
 * #2217 A5 (catalogue readers) a host that declares the C3 ML Routing gateway hands its mesh address as
 * [gateway]: the chat list is then read from the gateway's GET /v1/models first (its cached copy of the
 * same list, no key; its own `local/` experts dropped), and from [Catalogue.urls] only when the gateway
 * does not answer with at least one model. The embeddings, images and videos lists and the per-model
 * endpoints reads stay on the public catalogue: the gateway serves no copy of them.
 */
class ModelCatalogueRepository(
    private val cat: Catalogue, private val http: CatalogueFetch, private val cache: CatalogueStore,
    private val gateway: String = "",
    private val clock: () -> Long,
) {
    /** No gateway declared (the overload @JvmOverloads wrote before #2367: Kotlin/Wasm has no such annotation). */
    constructor(cat: Catalogue, http: CatalogueFetch, cache: CatalogueStore, clock: () -> Long) : this(cat, http, cache, "", clock)

    enum class Origin { LIVE, CACHED, STALE, SNAPSHOT }

    /** [prices] null = the snapshot; [missing] = curated ids a fetched catalogue no longer lists; [at] = when fetched. */
    data class Priced(val prices: Map<String, Price>?, val missing: Set<String>, val at: Long?, val origin: Origin)

    /** "Prices as of <date>": the fetch's UTC day, or the snapshot's pricing_as_of. */
    fun asOf(p: Priced): String = p.at?.let(::platformUtcDay) ?: cat.pricingAsOf

    fun fresh(at: Long, now: Long): Boolean = now >= at && now - at < cat.refreshHours * HOUR

    /** What is stored, without the network: the cached prices (fresh or stale) or the snapshot. */
    fun stored(): Priced {
        val hit = cache.get(KEY) ?: return Priced(null, emptySet(), null, Origin.SNAPSHOT)
        val p = runCatching { decode(hit.body) }.getOrNull() ?: return Priced(null, emptySet(), null, Origin.SNAPSHOT)
        return p.copy(at = hit.at, origin = if (fresh(hit.at, clock())) Origin.CACHED else Origin.STALE)
    }

    /** Fresh cache as is; otherwise one refresh, and when that fails, the stored prices. */
    fun load(): Priced {
        val s = stored()
        if (s.origin == Origin.CACHED) return s
        return refresh() ?: s
    }

    /** Every catalogue a section prices from, then each curated row's own endpoints; null when no catalogue answered. */
    fun refresh(): Priced? {
        val used = cat.sections.map { it.source }.toMutableSet()
        if (Source.IMAGES in used) used += Source.VIDEOS
        val lists = used.mapNotNull { s -> list(s)?.let { s to it } }.toMap()
        if (lists.isEmpty()) return null
        val tokens = lists.filterKeys { it == Source.CHAT || it == Source.EMBEDDINGS }.mapValues { (_, j) -> runCatching { OpenRouterPrices.list(j) }.getOrNull() }
        val images = lists[Source.IMAGES]?.let { runCatching { OpenRouterPrices.ids(it) }.getOrNull() }
        val videos = lists[Source.VIDEOS]?.let { runCatching { OpenRouterPrices.videos(it) }.getOrNull() }
        val videoIds = lists[Source.VIDEOS]?.let { runCatching { OpenRouterPrices.ids(it) }.getOrNull() }
        val prices = mutableMapOf<String, Price>()
        val missing = mutableSetOf<String>()
        val floors = mutableMapOf<String, Pair<Double?, Double?>>()
        for (section in cat.sections) for (row in section.rows) {
            when (section.source) {
                Source.CHAT, Source.EMBEDDINGS -> {
                    val listed = tokens[section.source] ?: continue
                    val p = listed[row.id]
                    if (p == null) { missing += row.id; continue }
                    val floor = floors.getOrPut(row.id) {
                        fetch(cat.urls.modelEndpoints.replace(ModelCatalogue.ID, row.id))?.let { runCatching { OpenRouterPrices.floor(it) }.getOrNull() } ?: (null to null)
                    }
                    prices[row.id] = OpenRouterPrices.withFloor(p, floor)
                }
                Source.IMAGES, Source.VIDEOS -> when {
                    images != null && row.id in images ->
                        fetch(cat.urls.imageEndpoints.replace(ModelCatalogue.ID, row.id))?.let { runCatching { OpenRouterPrices.image(it) }.getOrNull() }?.let { prices[row.id] = it }
                    videos != null && row.id in videos -> prices[row.id] = videos.getValue(row.id)
                    images != null && videoIds != null && row.id !in videoIds -> missing += row.id
                }
                Source.NONE -> Unit
            }
        }
        val now = clock()
        val out = Priced(prices, missing, now, Origin.LIVE)
        cache.put(KEY, encode(out), now)
        return out
    }

    private fun fetch(url: String): String? = runCatching { http.get(url) }.getOrNull()

    /** A section's list: the chat list from the gateway first when one is declared, else (and on any gateway miss) the public URL. */
    private fun list(s: Source): String? {
        if (s == Source.CHAT) gatewayChatList()?.let { return it }
        return cat.urls.list(s)?.let { fetch(it) }
    }

    /** The gateway's list without its local experts; null when no gateway is declared or it leaves no model (down, unreadable, its cache unavailable). */
    private fun gatewayChatList(): String? {
        val url = gatewayModelsUrl(gateway) ?: return null
        val body = fetch(url) ?: return null
        return runCatching { OpenRouterPrices.withoutLocal(body, GATEWAY_LOCAL_PREFIX) }.getOrNull()
            ?.takeIf { runCatching { OpenRouterPrices.ids(it).isNotEmpty() }.getOrDefault(false) }
    }

    companion object {
        const val KEY = "model-catalogue|v1"
        private const val HOUR = 3_600_000L

        /** #2217 the C3 ML Routing gateway's copy of the chat list, and the id prefix of its own self-hosted experts in it. */
        const val GATEWAY_PATH = "/v1/models"
        const val GATEWAY_LOCAL_PREFIX = "local/"

        /** The gateway's list URL for a declared mesh base ('' or blank = no gateway: null). */
        fun gatewayModelsUrl(base: String): String? =
            base.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { it + GATEWAY_PATH }

        fun encode(p: Priced): String {
            return buildJsonObject {
                putJsonObject("prices") {
                    p.prices.orEmpty().forEach { (id, v) ->
                        putJsonObject(id) {
                            put("u", v.unit.name)
                            for ((k, x) in listOf("i" to v.input, "o" to v.output, "fi" to v.floorInput, "fo" to v.floorOutput)) if (x != null) put(k, x)
                        }
                    }
                }
                put("missing", JsonArray(p.missing.sorted().map(::JsonPrimitive)))
            }.toString()
        }

        fun decode(s: String): Priced {
            val o = jsonObjectOf(s)
            val pr = o.getObject("prices")
            val prices = pr.keys.associateWith { id ->
                val v = pr.getObject(id)
                Price(PriceUnit.valueOf(v.getString("u")), v.num("i"), v.num("o"), v.num("fi"), v.num("fo"))
            }
            return Priced(prices, o.optArray("missing")?.map { it.asText() }.orEmpty().toSet(), null, Origin.LIVE)
        }
    }
}
