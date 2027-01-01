package com.diegonmarcos.cloudmediacenter.sync

import com.diegonmarcos.cloudmediacenter.pages.PageJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/* The declaration of the playlist sources (the media-sources dataset) and the owner's choices over it. */

val METHODS = listOf("direct", "apify")
private val KINDS = listOf("playlist", "board")
private val APIS = listOf("spotify", "youtube", "deezer")

@Serializable
data class Backend(
    val id: String = "",
    val label: String = "",
    val kind: String = "",
    val api: String = "",
    @SerialName("default_url") val defaultUrl: String = "",
) {
    val cloudflare: Boolean get() = kind == "cloudflare"

    /** The shared Apify store's key names (libs:scraper ApifyAccount). */
    val tokenKey: String get() = when {
        cloudflare -> "cloudflare.worker_token"
        api.isNotEmpty() -> "apify.token"
        else -> "apify.self.bearer"
    }
}

const val CF_REST_TOKEN = "cloudflare.api_token"
const val CF_ACCOUNT = "cloudflare.account_id"

@Serializable
data class Area(val id: String, val tab: String, val label: String = "", val icon: String = "")

@Serializable
data class PlaylistSource(
    val id: String,
    val area: String,
    val label: String = "",
    val kind: String,
    val method: String,
    val methods: List<String> = emptyList(),
    val api: String = "",
    @SerialName("token_key") val tokenKey: String = "",
    @SerialName("token_help") val tokenHelp: String = "",
    val actor: String = "",
    @SerialName("ref_label") val refLabel: String = "",
    val input: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class ApifyDecl(
    @SerialName("default_backend") val defaultBackend: String = "cloud",
    val backends: List<Backend> = emptyList(),
)

@Serializable
data class Perm(val name: String, val why: String)

@Serializable
data class AppPages(val perms: List<Perm> = emptyList(), val about: List<String> = emptyList())

@Serializable
data class MediaSources(
    val apify: ApifyDecl = ApifyDecl(),
    val areas: List<Area> = emptyList(),
    val sources: List<PlaylistSource> = emptyList(),
    @SerialName("app_pages") val appPages: AppPages = AppPages(),
)

data class ParsedSources(val decl: MediaSources, val errors: List<String>) {
    fun backend(id: String): Backend? =
        decl.apify.backends.firstOrNull { it.id == id }
            ?: decl.apify.backends.firstOrNull { it.id == decl.apify.defaultBackend }
            ?: decl.apify.backends.firstOrNull { it.id == "cloud" }
}

private val ACTOR = Regex("^[A-Za-z0-9_.~-]+/[A-Za-z0-9_.~-]+$")

/** A row that does not fit is left out and reported; nothing here throws. */
fun parseSources(text: String): ParsedSources {
    val d = runCatching { PageJson.decodeFromString(MediaSources.serializer(), text) }.getOrNull()
        ?: return ParsedSources(MediaSources(), listOf("not JSON"))
    val errors = mutableListOf<String>()
    val backends = d.apify.backends
        .filter { it.id.isNotEmpty() && (it.api.startsWith("https://") || it.defaultUrl.startsWith("https://")) }
        .map { if (it.label.isEmpty()) it.copy(label = it.id) else it }
    if (backends.none { it.id == "cloud" }) errors += "backends: Apify Cloud missing"
    if (d.apify.defaultBackend != "cloud") errors += "default_backend must be cloud (Crawlee is opt-in)"
    val seen = mutableSetOf<String>()
    val sources = d.sources.mapNotNull { s ->
        val methods = s.methods.ifEmpty { listOf(s.method) }.filter { it in METHODS }
        val why = when {
            !s.id.matches(Regex("^[a-z0-9-]+$")) -> "bad id"
            !seen.add(s.id) -> "duplicate id"
            d.areas.none { it.id == s.area } -> "unknown area ${s.area}"
            s.kind !in KINDS -> "kind must be playlist or board"
            s.method !in methods -> "method must be direct or apify and listed in methods"
            "apify" in methods && !s.actor.matches(ACTOR) -> "an apify source needs an actor id user/name"
            "direct" in methods && s.api !in APIS -> "a direct source needs a known api"
            else -> ""
        }
        if (why.isNotEmpty()) errors += "${s.id}: $why"
        if (why.isEmpty()) s.copy(methods = methods) else null
    }
    val def = if (backends.any { it.id == d.apify.defaultBackend }) d.apify.defaultBackend else "cloud"
    return ParsedSources(d.copy(apify = ApifyDecl(def, backends), sources = sources), errors)
}

/** The owner's choice for one source, stored as web/cmc_sources_cfg_v1. */
@Serializable
data class SourceChoice(val enabled: Boolean = false, val method: String = "", val actor: String = "", val ref: String = "")

data class Effective(val source: PlaylistSource, val method: String, val actor: String, val ref: String, val enabled: Boolean) {
    val id: String get() = source.id

    /** "" when it can run, else why not. */
    fun blocked(): String = when {
        !enabled -> "off"
        method == "apify" -> if (actor.isNotEmpty() && ref.isNotEmpty()) "" else "needs an actor and a URL"
        source.api == "deezer" -> if (ref.isNotEmpty()) "" else "needs a Deezer user id"
        else -> ""
    }
}

fun effective(source: PlaylistSource, choices: Map<String, SourceChoice>): Effective {
    val c = choices[source.id] ?: SourceChoice()
    val method = if (c.method in source.methods) c.method else source.method
    val actor = c.actor.trim().takeIf { it.matches(ACTOR) } ?: source.actor
    return Effective(source, method, actor, c.ref.trim(), c.enabled)
}

fun validToken(token: String): String = token.trim().takeIf { t -> t.length >= 8 && t.none { it.isWhitespace() } }.orEmpty()

/** The API base of a backend; the self-hosted one takes the owner's URL or its declared default, ending in /v2. */
fun apiBase(backend: Backend, selfUrl: String): String {
    if (backend.api.isNotEmpty()) return backend.api
    val url = (selfUrl.trim().takeIf { it.startsWith("https://") } ?: backend.defaultUrl).trim().trimEnd('/')
    return if (url.endsWith("/v2")) url else "$url/v2"
}
