package com.diegonmarcos.cloudsocials

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** #2527 assets/socials/socials.json, the ONE declaration of categories, social apps and accounts. */
data class Account(
    val id: String, val handle: String, val url: String, val profile: String, val notifications: String, val mentions: String,
    val dms: String, val confirmed: Boolean, val stats: String,
)

data class SocialApp(
    val id: String, val label: String, val color: Long, val accounts: List<Account>, val sessionCookie: String, val search: String,
    val compose: String, val limit: Int, val externalSignIn: Boolean, val frameable: Boolean, val edit: String,
)

data class Category(val id: String, val label: String, val apps: List<SocialApp>)

data class Socials(
    val categories: List<Category>, val statsBase: String, val statsFields: List<String>, val selfHosted: List<String>, val custom: List<String>,
) {
    /** The app row of a tab; Feed has All and then every app. */
    fun apps(tab: String): List<SocialApp> =
        if (tab == FEED) listOf(ALL) + categories.flatMap { it.apps } else categories.firstOrNull { it.id == tab }?.apps.orEmpty()

    /** The accounts a tab-wide page (Compose, Insights, Search) works on, each with its app. */
    fun accounts(tab: String): List<Pair<SocialApp, Account>> = apps(tab).flatMap { a -> a.accounts.map { a to it } }

    companion object {
        const val DOC = "socials"
        const val ASSET = "socials/socials.json"
        const val FEED = "feed"
        val ALL = SocialApp("all", "All", 0xFFE50914, emptyList(), "", "", "", 0, false, false, "")

        fun parse(text: String): Socials {
            val root = Json.parseToJsonElement(text) as JsonObject
            return Socials(
                categories = root.objects("categories").map { c ->
                    Category(c.str("id"), c.str("label"), c.objects("apps").map { app(it) })
                },
                statsBase = root.str("stats_base"),
                statsFields = root.strings("stats_fields"),
                selfHosted = root.strings("self_hosted"),
                custom = root.strings("custom"),
            )
        }

        private fun app(a: JsonObject) = SocialApp(
            id = a.str("id"), label = a.str("label"), color = 0xFF000000 or a.str("color").removePrefix("#").toLong(16),
            accounts = a.objects("accounts").map { o ->
                val url = o.str("url")
                Account(
                    o.str("id"), o.str("handle"), url, o.str("profile").ifEmpty { url }, o.str("notifications"), o.str("mentions"),
                    o.str("dms"), o.str("confirmed") != "false", o.str("stats"),
                )
            },
            sessionCookie = a.str("session_cookie"), search = a.str("search"), compose = a.str("compose"), limit = a.str("limit").toIntOrNull() ?: 0,
            externalSignIn = a.str("external_sign_in") == "true", frameable = a.str("frameable") == "true", edit = a.str("edit"),
        )
    }
}

internal fun JsonElement?.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().map { it.obj() }
internal fun JsonObject.strings(key: String): List<String> = (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

/** The pages of a tab: its favourites first (the default), then the icons to its right. */
enum class Page(val id: String, val icon: String) {
    FAVOURITES("favourites", "favourites"), SEARCH("search", "search"), PLAYER("player", "play_circle"),
    COMPOSE("compose", "edit"), INSIGHTS("insights", "insights");

    companion object {
        fun of(tab: String): List<Page> = if (tab == Socials.FEED) entries - PLAYER else entries
    }
}

/** What is selected, per tab: the app, the account of each app, the page, the player engine. */
data class Selection(
    val tab: String,
    val app: Map<String, String> = emptyMap(),
    val account: Map<String, String> = emptyMap(),
    val page: Map<String, Page> = emptyMap(),
) {
    fun app(s: Socials): SocialApp = s.apps(tab).let { apps -> apps.firstOrNull { it.id == app[tab] } ?: apps.first() }
    fun account(s: Socials): Account? = app(s).let { a -> a.accounts.firstOrNull { it.id == account[a.id] } ?: a.accounts.firstOrNull() }
    fun page(): Page = page[tab] ?: Page.FAVOURITES
    fun open(tab: String) = copy(tab = tab)
    fun pickApp(id: String) = copy(app = app + (tab to id))
    fun pickAccount(appId: String, id: String) = copy(account = account + (appId to id))
    fun pickPage(p: Page) = copy(page = page + (tab to p))

    /** The address after "cloud-socials / <tab>". */
    fun address(s: Socials): String = listOfNotNull(app(s).id, account(s)?.handle).joinToString(" / ")
}

/** The sign-in store of one account: its own cookie jar, so several accounts of one platform stay signed in at once. */
fun storeName(appId: String, accountId: String): String = "social-$appId-$accountId"

/** Percent-encodes a query value. */
fun encode(text: String): String = text.encodeToByteArray().joinToString("") { b ->
    val c = b.toInt().toChar()
    if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~") c.toString()
    else "%" + (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
}
