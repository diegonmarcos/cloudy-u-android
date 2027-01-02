package com.diegonmarcos.superapp.wallet

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * SharedPreferences-backed wallet — list of cards (loyalty / membership /
 * transit / boarding / TOTP preview) rendered by the Compose WalletDeck.
 *
 * Mock seed populates on first read so the surface has something to
 * show before the user imports anything. Real import paths (.pkpass,
 * paste-config, etc.) wire on top of [push].
 */
object WalletStore {
    private const val PREFS = "wallet_store"
    private const val KEY   = "cards"
    /** Bump when the mock seed contents change so dev/test installs
     *  automatically reseed on next open. Real user-added cards are
     *  the casualty here, but during mock-data phase nobody's adding
     *  cards yet — the import path lands later. */
    private const val SEED_VERSION = 13
    private const val SEED_VERSION_KEY = "seed_version"

    /** A single card. Visual variants picked by [kind]; the deck
     *  composable maps kind → background + accent colour.
     *
     *  [eventAt] partitions the wallet into the two top-level surfaces:
     *  Cards (eventAt == 0L → long-lasting credentials like a debit
     *  card, transit pass, gym membership) and Tickets (eventAt > 0L
     *  → event-bound passes — flights, trains, concerts, theatre).
     *  The Calendar tab is just the Tickets list, regrouped by date. */
    data class Card(
        val id: String,
        val kind: String,        // "vcard" | "vcard_imported" | "credit" | "debit" | "transit" | "gym" | "flight" | "train" | "music" | "theater" | "id_*" | "doc_*" | …
        val brand: String,       // top-line label (e.g. "TIDAL")
        val tagline: String,     // sub-line (e.g. "Premium · since 2018")
        val accent: Long,        // ARGB int (e.g. 0xFF111827) — packed into Long so signed ints survive JSON
        val barcode: String = "",
        val number: String = "", // visible identifier, e.g. card number, member id
        val eventAt: Long = 0L,  // epoch millis of the ticket event; 0 = no event (long-lasting card)
        val eventLocation: String = "", // venue / origin → destination, free-form
        val category: String = "", // "" | "card" | "id" | "doc" | "booking" — drives tab routing
        val country: String = "",  // "es" | "br" | "" — drives IDs tab country filter
        val checkOutAt: Long = 0L, // booking check-out epoch; 0 = not a range booking. eventAt = check-in.
        val network: String = "",  // pay cards: "mastercard" | "visa"
        val account: String = "",  // pay cards: the currency or linked account label
        val image: String = "",    // pay cards: the card art (assets/wallet/<image>.webp)
        val status: String = "",   // pay cards: "private" = last four and expiry come from PayDetails
    ) {
        /** Bookings are range-bound (hotel stays etc.): category "booking",
         *  check-in [eventAt] + check-out [checkOutAt]. Kept out of the
         *  ticket surfaces even though they also carry eventAt > 0. */
        val isBooking: Boolean get() = category == "booking" && eventAt > 0L

        /** A booking whose check-out has passed → moves to Bookings › Archive. */
        val isPastBooking: Boolean get() = isBooking && checkOutAt in 1 until WalletDates.now()

        /** Nights spanned by a booking (check-out − check-in, floored). */
        val nights: Int get() =
            if (isBooking && checkOutAt > eventAt) ((checkOutAt - eventAt) / 86_400_000L).toInt() else 0

        /** Convenience — distinguishes Cards from Tickets without
         *  having to read [eventAt] directly at every call site.
         *  Bookings carry eventAt too, so exclude them explicitly. */
        val isTicket: Boolean get() = eventAt > 0L && category != "booking"

        /** True for tickets whose event time has passed. Drives the
         *  Archive view inside the Tickets tab — upcoming tickets stay
         *  in the main list, past ones automatically move to Archive. */
        val isPastTicket: Boolean get() = isTicket && eventAt < WalletDates.now()

        fun toJson(): JsonObject = buildJsonObject {
            put("id", id)
            put("kind", kind)
            put("brand", brand)
            put("tagline", tagline)
            put("accent", accent)
            put("barcode", barcode)
            put("number", number)
            put("eventAt", eventAt)
            put("eventLocation", eventLocation)
            put("category", category)
            put("country", country)
            put("checkOutAt", checkOutAt)
            put("network", network)
            put("account", account)
            put("image", image)
            put("status", status)
        }
        companion object {
            fun fromJson(o: JsonObject): Card = Card(
                id            = o.text("id", randomId()),
                kind          = o.text("kind", "loyalty"),
                brand         = o.text("brand"),
                tagline       = o.text("tagline"),
                accent        = o.long("accent", 0xFF111827L),
                barcode       = o.text("barcode"),
                number        = o.text("number"),
                eventAt       = o.long("eventAt"),
                eventLocation = o.text("eventLocation"),
                category      = o.text("category"),
                country       = o.text("country"),
                checkOutAt    = o.long("checkOutAt"),
                network       = o.text("network"),
                account       = o.text("account"),
                image         = o.text("image"),
                status        = o.text("status"),
            )
        }
    }

    /** All cards. On first read (or version bump) loads entirely from
     *  assets/wallet.json — the single source of truth for all mock data. */
    fun all(env: WalletEnv): List<Card> {
        return curated(env.walletJson, stored(env))
    }

    /**
     * #2528 what the wallet shows of [cards], on a fresh install and an old one alike: the declared `account.card` first, every
     * declared pay card (`cards`) an older seed lacks, and none of the records `home.retired` names. The user's own records are untouched.
     */
    fun curated(walletJson: String, cards: List<Card>): List<Card> {
        val root = runCatching { Json.parseToJsonElement(walletJson).jsonObject }.getOrNull() ?: return cards
        val account = (root["account"] as? JsonObject)?.get("card") as? JsonObject
        val retired = ((root["home"] as? JsonObject)?.get("retired") as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }.toSet()
        val declared = (root["cards"] as? JsonArray).orEmpty().map { Card.fromJson(it.jsonObject) }
        return (listOfNotNull(account?.let(Card::fromJson)) + cards + declared).distinctBy { it.id }.filterNot { it.id in retired }
    }

    private fun stored(env: WalletEnv): List<Card> {
        val raw = env.prefs.getString(KEY)
        if (raw == null || env.prefs.getInt(SEED_VERSION_KEY) != SEED_VERSION) {
            val seed = runCatching { parseWalletJsonText(env.walletJson) }.getOrDefault(emptyList())
            saveAll(env, seed)
            env.prefs.putInt(SEED_VERSION_KEY, SEED_VERSION)
            return seed
        }
        return runCatching {
            Json.parseToJsonElement(raw).jsonArray.map { Card.fromJson(it.jsonObject) }
        }.getOrDefault(emptyList())
    }

    /** Parse a wallet JSON string. Sections:
     *  vcards/cards/passes/tickets → no forced category (category="" unless set);
     *  ids/docs → category forced from section name.
     *  tickets support daysFromNow+eventHour+eventMinute for relative eventAt. */
    fun parseWalletJsonText(text: String): List<Card> {
        val root   = Json.parseToJsonElement(text).jsonObject
        val result = mutableListOf<Card>()
        fun section(name: String): List<JsonObject> = (root[name] as? JsonArray).orEmpty().map { it.jsonObject }
        // #2489 an id or doc with no number / tagline of its own gets the mock ones of the declared seed
        val holder = runCatching { Specimens.parse(text).holder }.getOrNull()
        // sections with a forced default category
        mapOf("ids" to "id", "docs" to "doc", "passes" to "pass").forEach { (name, defaultCat) ->
            section(name).forEach { obj ->
                val filled = if ("category" in obj) obj else JsonObject(obj + ("category" to JsonPrimitive(defaultCat)))
                result.add(mocked(Card.fromJson(filled), holder))
            }
        }
        // sections with no forced category: vcards, cards
        for (name in listOf("vcards", "cards")) section(name).forEach { result.add(Card.fromJson(it)) }
        // tickets: compute eventAt from daysFromNow/eventHour/eventMinute if present
        for (obj in section("tickets")) {
            val card = Card.fromJson(obj)
            result.add(
                if ("daysFromNow" in obj && "eventAt" !in obj) {
                    card.copy(eventAt = WalletDates.at(obj.long("daysFromNow").toInt(), obj.long("eventHour", 20).toInt(), obj.long("eventMinute").toInt()))
                } else {
                    card
                },
            )
        }
        // bookings: range-bound stays. category forced "booking". Relative dates via
        // daysFromNow (check-in) + nights → eventAt (check-in 15:00) and checkOutAt (12:00).
        for (obj in section("bookings")) {
            var card = Card.fromJson(obj).copy(category = "booking")
            if ("daysFromNow" in obj && "eventAt" !in obj) {
                val days = obj.long("daysFromNow").toInt()
                card = card.copy(eventAt = WalletDates.at(days, obj.long("checkInHour", 15).toInt(), 0))
                if ("nights" in obj && "checkOutAt" !in obj) {
                    card = card.copy(checkOutAt = WalletDates.at(days + obj.long("nights").toInt(), obj.long("checkOutHour", 12).toInt(), 0))
                }
            }
            result.add(card)
        }
        return result
    }

    private fun mocked(card: Card, holder: MockHolder?): Card {
        if (holder == null || (card.category != "id" && card.category != "doc")) return card
        val fields = MockDocument.fields(card.kind, card.id, holder)
        return card.copy(
            number = card.number.ifEmpty { fields.getValue("number") },
            tagline = card.tagline.ifEmpty { MockDocument.tagline(card.kind, fields) },
        )
    }

    /** Import from a user-supplied wallet JSON. Replaces all categorized
     *  cards (ids/docs/passes) while keeping uncategorized cards (banking,
     *  vcard, tickets) and user-added uncategorized cards intact. */
    fun importFromJson(env: WalletEnv, text: String): String = runCatching {
        val imported = parseWalletJsonText(text)
        val existing = all(env).filter { it.category.isEmpty() }
        saveAll(env, existing + imported)
        "Imported ${imported.size} item(s) ✓"
    }.getOrElse { "Error: ${it.message}" }

    fun saveAll(env: WalletEnv, cards: List<Card>) {
        env.prefs.putString(KEY, JsonArray(cards.map { it.toJson() }).toString())
    }

    fun push(env: WalletEnv, card: Card) = saveAll(env, listOf(card) + all(env))

    /** Replace an existing card in place (matched by id). No-op if the id
     *  is unknown — keeps the deck immutable from the caller's POV. Used
     *  by the per-card config screen to persist edits. */
    fun update(env: WalletEnv, card: Card) {
        val current = all(env).toMutableList()
        val idx = current.indexOfFirst { it.id == card.id }
        if (idx < 0) return
        current[idx] = card
        saveAll(env, current)
    }

    fun remove(env: WalletEnv, id: String) = saveAll(env, all(env).filterNot { it.id == id })

    fun clear(env: WalletEnv) = env.prefs.clear()
}

internal fun JsonObject.text(key: String, default: String = ""): String = (this[key] as? JsonPrimitive)?.contentOrNull ?: default
internal fun JsonObject.long(key: String, default: Long = 0L): Long =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: default

@OptIn(ExperimentalUuidApi::class)
internal fun randomId(): String = Uuid.random().toString()
