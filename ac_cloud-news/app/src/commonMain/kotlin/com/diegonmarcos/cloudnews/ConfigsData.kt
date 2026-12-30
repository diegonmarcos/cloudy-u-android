package com.diegonmarcos.cloudnews

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What Configs needs on top: the declarations, the Apify backend's settings and the optional YouTube key. No secret is ever read back. */
interface ConfigsHost : NewsHost, PageKeys {
    fun sourceDecl(): String
    fun eventConfig(): String
    fun hasKey(): Boolean

    /** The page bridge's settings methods (apifyConfig, apifySet*, setKey), string arguments, JSON answer. */
    fun configure(method: String, vararg args: String): String
}

/** The words of Configs, the same as the page's (held by ConfigsTabParityTest). */
object ConfigText {
    const val TITLE = "Configs"
    const val MEDIA_INTRO = "Every media source and how it is fetched (data/source-decl.json). Apify sources run on the backend chosen in Apify; Direct sources are read straight from the handset."
    const val APIFY_INTRO = "Where Apify-method sources run, and the secret that pays for them. Apify Cloud is the default; the self-hosted Cloudy Crawlee is opt-in. Secrets are stored encrypted on this device and never shown again."
    const val EVENTS_INTRO = "Where the Events tab looks (data/source-decl.json). Ticketers run as Apify actors on the backend chosen in Apify (token needed) and are off until you switch them on; the public calendars are read on the phone. Tap a source to change its actor. Check each site's terms before enabling it."

    const val APPEARANCE = "Appearance"
    const val APPEARANCE_NOTE = "Dark is the default. System follows your device's light/dark setting and updates live."
    val THEMES = listOf("dark" to "Dark", "light" to "Light", "system" to "System")

    const val SOURCE = "Source"
    const val SOURCE_NOTE = "Pick where articles come from. Only the self-hosted GDELT source provides tone/sentiment and timeline data — public RSS feeds carry headlines only."
    const val PRIVACY = "Reading from a publisher's own feed (Google, BBC, etc.) means that publisher sees your device's IP address and the fact that you're interested in that feed — the self-hosted GDELT source does not have this effect."
    const val NO_SOURCES = "No sources available."
    const val MESH = "mesh required"

    const val TOPICS = "Topics"
    const val TOPICS_NOTE = "The GDELT queries this app tracks. Only query-driven sources (GDELT, Google News search) use these — a fixed feed like BBC or Al Jazeera ignores this list."
    const val LABEL = "Label"
    const val LABEL_HINT = "e.g. Space"
    const val QUERY = "GDELT query"
    const val QUERY_HINT = "e.g. space exploration"
    const val ADD_TOPIC = "Add topic"
    const val ENTER_QUERY = "Enter a GDELT query"
    const val ADD_FAILED = "Could not add topic"
    const val UPDATE_FAILED = "Could not update topic"
    const val REMOVE_FAILED = "Could not remove topic"
    const val REMOVE = "Remove topic"
    const val NO_TOPICS = "No topics yet. Add one above."
    const val ARTICLES = " articles"

    const val DEMO = "Demo data"
    const val DEMO_NOTE = "Auto shows demo data only while your real topics/articles are empty, and switches itself to real data the moment any land. On always shows demo; Off never does (even if that means empty lists). Demo headlines are fabricated and deliberately generic — never real reporting."
    val DEMO_MODES = listOf("auto" to "Auto", "on" to "On", "off" to "Off")
    const val DEMO_ON = "On — demo data is always shown, even once the bridge has real topics and articles."
    const val DEMO_IS_OFF = "Off — your real data is always shown, including genuine empty states."

    const val API = "API"
    const val BASE_URL = "Base URL"
    const val REFRESH_SECONDS = "Refresh interval (s)"
    const val MAX_ARTICLES = "Max articles / topic"
    const val SAVE = "Save"
    const val SAVED = "Saved."
    const val SAVE_FAILED = "Could not save."

    const val REFRESH = "Refresh"
    const val REFRESH_NOW = "Refresh now"
    const val STATUS = "Status:"
    const val REFRESHING = "refreshing…"
    const val LAST_FETCH = "Last fetch: "

    const val IMAGES = "Images"
    const val IMAGES_NOTE = "On by default: article thumbnails load lazily from arbitrary publisher domains, which leaks your IP to every outlet whose thumbnail loads and breaks offline use. Turn off if you'd rather browse headline-only."
    const val IMAGES_FAIL_NOTE = "Some thumbnails may still fail to load: this app blocks insecure (http://) images outright, and not every publisher serves their images over https."
    const val SHOW_IMAGES = "Show article images"

    const val APIFY = "Apify"
    const val DIRECT = "Direct"
    const val NONE_DECLARED = "None declared."
    const val DEFAULT = "Default"
    const val IGNORED = " declaration row(s) ignored: "

    const val RUN_ON = "Run actors on"
    const val ABOUT_CLOUDFLARE = "Cloudflare Browser Run: headless-browser rendering (developers.cloudflare.com/browser-rendering). A source renders its first start URL as Markdown, through your deployed edge-md-scraper Worker (Worker URL, default) or the REST API (account id plus an API token with Browser Rendering permission, billed to your Cloudflare account)."
    const val ABOUT_SELF = "The fleet's own Apify-compatible runner (Crawlee Cloud, reached over the mesh). Same API as Apify Cloud; nothing is billed by Apify."
    const val ABOUT_APIFY = "Apify's cloud. Actors run on your Apify account and bill it. Paste your API token (console.apify.com, Settings, Integrations)."
    val CF_MODES = listOf("worker" to "Worker URL", "rest" to "REST API")
    const val WORKER_URL = "Worker URL"
    const val ACCOUNT_ID = "Account id"
    const val ACCOUNT_HINT = "32 hex characters"
    const val FLEET_BEARER = "Fleet bearer"
    const val API_TOKEN = "API token"
    const val WORKER_TOKEN = "Worker bearer token"
    const val CF_TOKEN = "Cloudflare API token"
    const val APIFY_TOKEN = "Apify API token"
    const val SAVED_ENCRYPTED = " (saved, encrypted)"
    const val STORED = "Stored encrypted on this device."
    const val NOTHING_STORED = "Nothing stored for this backend: Apify sources will ask for it."
    const val CLEAR = "Clear"
    const val APIFY_SOURCES = "Apify sources"

    const val KEY_TITLE = "YouTube Data API key (optional)"
    const val KEY_NOTE = "The feed needs no key (public channel RSS). With a key, cards also show the duration and exact views, and Shorts and live videos are told apart. Stored encrypted, never shown again. "
    const val KEY_STORED = "A key is stored."
    const val NO_KEY = "No key stored."
    const val KEY_HINT = "API key"
}

data class ApifyBackendRow(val id: String, val label: String, val selfHosted: Boolean, val cloudflare: Boolean, val hasToken: Boolean)
data class ApifySettings(
    val backends: List<ApifyBackendRow>, val backend: String, val selfUrl: String, val accountId: String, val cfMode: String, val workerUrl: String,
) {
    val current: ApifyBackendRow? get() = backends.firstOrNull { it.id == backend } ?: backends.firstOrNull()
}

fun apifySettingsOf(raw: String): ApifySettings {
    val c = bridgeAnswer(raw).asObject()
    val has = c["hasToken"].asObject()
    val backends = c["backends"].arr().map { it.asObject() }
        .map { ApifyBackendRow(it["id"].str(), it["label"].str(), it["selfHosted"].flag(), it["cloudflare"].flag(), has[it["id"].str()].flag()) }
    return ApifySettings(backends, c["backend"].str(), c["selfUrl"].str(), c["accountId"].str(), c["cfMode"].str(), c["workerUrl"].str())
}

/** What Save sends: the page's defaults stand in for a number that is not one. */
fun configJson(base: String, seconds: String, max: String): String = JsonObject(
    mapOf(
        "base" to JsonPrimitive(base.trim()),
        "refreshSeconds" to JsonPrimitive(seconds.trim().toIntOrNull()?.takeIf { it != 0 } ?: 60),
        "maxArticles" to JsonPrimitive(max.trim().toIntOrNull()?.takeIf { it != 0 } ?: 50),
    ),
).toString()

/** The engine's refresh run, line by line as the page lists it. */
data class RunStatus(val running: Boolean, val ok: String, val failed: String, val lastFetch: Long?, val messages: List<String>) {
    val line: String get() = if (running) ConfigText.REFRESHING else "idle — ok ${ok.ifEmpty { "0" }}, failed ${failed.ifEmpty { "0" }}"
}

fun runStatusOf(raw: String): RunStatus {
    val s = bridgeAnswer(raw).asObject()
    return RunStatus(s["running"].flag(), s["ok"].str(), s["failed"].str(), s["lastFetch"].str().toLongOrNull(), s["messages"].arr().map { it.str() })
}

/** `{ok, error}` of a write; the reason when it did not happen, else null. */
fun refusal(raw: String): String? {
    val a = runCatching { Json.parseToJsonElement(raw).asObject() }.getOrNull() ?: return ConfigText.SAVE_FAILED
    return if (a["ok"].str() == "false") a["error"].str().ifEmpty { ConfigText.SAVE_FAILED } else null
}
