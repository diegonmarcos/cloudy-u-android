package com.diegonmarcos.cloudcalc

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Every rule a mode applies that is not drawing — pure functions, so the JVM suite holds each
 * mode to its golden behaviour without a device or an engine.
 */
object Logic {
    /** The token under the cursor at the end of [text], for autocomplete: letters/digits/_ only. */
    fun lastWord(text: String): String = text.takeLastWhile { it.isLetterOrDigit() || it == '_' }
        .let { if (it.firstOrNull()?.isLetter() == true) it else "" }

    private val TEMPLATE_FIELD = Regex("""\{(\w+)\}""")

    /** The field ids a form expression names, in order. */
    fun templateFields(template: String): List<String> = TEMPLATE_FIELD.findAll(template).map { it.groupValues[1] }.toList()

    /** A form expression with every {field} replaced by that field's trimmed value. */
    fun fill(template: String, values: Map<String, String>): String =
        TEMPLATE_FIELD.replace(template) { values[it.groupValues[1]]?.trim().orEmpty() }

    /**
     * What the engine parses: the pretty operator glyphs a keyboard, a paste or a reused entry may carry
     * (÷ ∕ ／ ⁄ for division, × ✕ ⋅ · for multiplication, − for minus) become / * -. The text on screen is
     * left as typed; only what is sent to the engine is normalised.
     */
    fun normalize(expr: String): String = buildString(expr.length) {
        expr.forEach { c -> append(when (c) {
            '÷', '∕', '／', '⁄' -> '/'
            '×', '✕', '⋅', '·' -> '*'
            '−' -> '-'
            else -> c
        }) }
    }

    /** The converter's expression: libqalculate's own `to` conversion. */
    fun convert(value: String, from: String, to: String): String = "(${normalize(value).trim()}) $from to $to"

    /** A mode's eval options with [overrides] applied (a chip pick, a base column). */
    fun options(base: String, overrides: Map<String, Int>): String =
        JsonObject(obj(base.ifBlank { "{}" }).orEmpty() + overrides.mapValues { JsonPrimitive(it.value) }).toString()

    data class Result(val ok: Boolean, val text: String, val messages: List<String>, val error: String)

    /** The engine's eval answer, or its {"error"} when the engine is not ready. */
    fun result(json: String): Result {
        val o = obj(json) ?: return Result(false, "", emptyList(), json)
        val msgs = o["messages"] as? JsonArray
        return Result(
            ok = o.flag("ok"),
            text = o.str("result"),
            messages = msgs.orEmpty().map { (it as? JsonObject)?.str("text").orEmpty() },
            error = o.str("error"),
        )
    }

    /**
     * How an engine answer is shown: thousands grouped with "," and "." for decimals, via the Sheets formatter
     * (one source). Only base-10 output is grouped; precision, sci notation, Error and ∞ are untouched.
     * #2240 with a [rounding] (Configs ▸ Calc) a base-10 answer is first rounded to its decimals (Rounding.apply).
     */
    fun shown(text: String, outBase: Int = 10, rounding: Rounding.Setting? = null): String =
        if (outBase == 10) com.diegonmarcos.cloudcalc.sheet.Fmt.groupNumbers(rounding?.let { Rounding.apply(text, it) } ?: text) else text

    /** What a copy puts on the clipboard: the engine's plain answer, no separators, so it pastes anywhere. */
    fun copied(r: Result): String = r.text

    /** The current value of eval option [key]: an override, else the mode's own, else [def]. */
    fun optionValue(options: String, key: String, def: Int): Int =
        obj(options.ifBlank { "{}" })?.int(key) ?: def

    data class Item(val name: String, val title: String, val kind: String, val category: String)

    /** The engine's complete/items rows; an {"error"} answer is no rows. */
    fun items(json: String): List<Item> = runCatching {
        (Json.parseToJsonElement(json) as JsonArray).map { e -> (e as JsonObject).let { o -> Item(o.need("name"), o.str("title"), o.str("kind"), o.str("category")) } }
    }.getOrDefault(emptyList())

    data class Plot(val xs: List<Double>, val ys: List<Double?>, val error: String)

    /** The engine's plot answer: a y that is not a finite real arrives as null and stays a gap. */
    fun plot(json: String): Plot {
        val o = obj(json) ?: return Plot(emptyList(), emptyList(), json)
        return Plot(
            (o["x"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN },
            (o["y"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { v -> v.isFinite() } },
            o.str("error"),
        )
    }

    /** A kept result; [decision] is a follow-up question's JSON (#770 Addendum A), "" when none was asked. */
    data class Entry(val mode: String, val expr: String, val result: String, val decision: String = "", val ts: Long = 0L, val kind: String = "", val meta: String = "")

    /** Newest first, every press kept (a timestamp tells two presses apart), at most [max] kept. */
    fun remember(history: List<Entry>, e: Entry, max: Int): List<Entry> = (listOf(e) + history).take(max)

    /** The history kind of a currency conversion kept by Exchange; its [Entry.meta] is [exchangeMeta]'s JSON. */
    const val KIND_EXCHANGE = "exchange"

    fun exchangeMeta(from: String, amount: String, to: String, rate: Double?, source: String, asOfMs: Long): String = buildJsonObject {
        put("from", from); put("amount", amount); put("to", to)
        if (rate == null) put("rate", JsonNull) else put("rate", rate)
        put("source", source); put("asof", asOfMs)
    }.toString()

    fun encode(history: List<Entry>): String = buildJsonArray {
        history.forEach { e ->
            add(buildJsonObject {
                put("mode", e.mode); put("expr", e.expr); put("result", e.result)
                if (e.decision.isNotEmpty()) put("decision", e.decision)
                if (e.ts != 0L) put("ts", e.ts)
                if (e.kind.isNotEmpty()) put("kind", e.kind)
                if (e.meta.isNotEmpty()) put("meta", e.meta)
            })
        }
    }.toString()

    fun decode(json: String?): List<Entry> = runCatching {
        (Json.parseToJsonElement(json ?: "[]") as JsonArray).map { e ->
            (e as JsonObject).let { o -> Entry(o.need("mode"), o.need("expr"), o.need("result"), o.str("decision"), o.str("ts").toLongOrNull() ?: 0L, o.str("kind"), o.str("meta")) }
        }
    }.getOrDefault(emptyList())
}

/** [text] as a JSON object, null when it is not one. */
internal fun obj(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
/** The value of [key] as text ("" when absent or null), as org.json's optString reads it. */
internal fun JsonObject.str(key: String): String = when (val v = get(key)) {
    null, JsonNull -> ""
    is JsonPrimitive -> v.content
    else -> v.toString()
}
internal fun JsonObject.need(key: String): String = requireNotNull(get(key)) { "no $key" }.let { str(key) }
internal fun JsonObject.int(key: String): Int? = str(key).toDoubleOrNull()?.toInt()
internal fun JsonObject.flag(key: String): Boolean = str(key).equals("true", ignoreCase = true)
