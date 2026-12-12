package com.diegonmarcos.superapp.devtools

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2101 THE BACKGROUND STATUS of a fleet app that works in the background, on its fleet IPC door: group `background`, op `card`
 * (`background/card`), and op `act` (`background/act?id=<action id>`). It is what the SuperApp's notification centre card of the app shows,
 * by the app's OWN word, never inferred from the notification shade:
 *   {version, app, pkg, id, running, state, title, fields: [{key, value}], actions: [{id, kind, label}], generated}
 * `running` is the app's own claim about its own machinery (Cloud Mail: its push service is up; Cloud Store: its fleet pass is armed), read
 * from the live process when the door is called (a provider call starts the process, so a reply proves the process answers; the claim
 * inside it is what says whether the work runs). `fields` are the SAME fields the app's own card builder produces (the declared
 * "Background Apps" card: BackgroundApps.Field), so the shade card and the in-app card cannot drift. [producer] answers `card`, [actor]
 * runs an action id and says whether it knew it. Pure rules ([toJson], [parse]) are unit-tested in BackgroundStatusTest.
 */
object BackgroundStatus {
    const val GROUP = "background"
    const val OP_CARD = "card"
    const val OP_ACT = "act"
    const val VERSION = 1
    /** #2101 the state of the answer of an app that cannot say (no producer, or the producer failed): the reader treats it as no answer. */
    const val NO_STATUS = "no_status"

    data class Field(val key: String, val value: String)
    /** [kind]: the card button kind (sync, open, pause, stop, other). */
    data class Action(val id: String, val kind: String, val label: String)
    data class Card(
        val app: String, val pkg: String, val id: Int, val running: Boolean, val state: String, val title: String,
        val fields: List<Field>, val actions: List<Action>, val generated: Long,
    ) {
        /** The rows the card draws: each field as "key: value" (a field without a key is its value), blank values dropped. */
        fun lines(): List<String> = fields.filter { it.value.isNotBlank() }.map { if (it.key.isEmpty()) it.value else "${it.key}: ${it.value}" }
    }

    fun toJson(c: Card): JSONObject = JSONObject().put("version", VERSION).put("app", c.app).put("pkg", c.pkg).put("id", c.id)
        .put("running", c.running).put("state", c.state).put("title", c.title).put("generated", c.generated)
        .put("fields", JSONArray(c.fields.map { JSONObject().put("key", it.key).put("value", it.value) }))
        .put("actions", JSONArray(c.actions.map { JSONObject().put("id", it.id).put("kind", it.kind).put("label", it.label) }))

    /** The reader's side: null when the body is not a version-[VERSION] card. */
    fun parse(body: String): Card? = runCatching {
        val o = JSONObject(body)
        if (o.optInt("version") != VERSION) return null
        val fs = o.optJSONArray("fields") ?: JSONArray()
        val ac = o.optJSONArray("actions") ?: JSONArray()
        Card(o.optString("app"), o.optString("pkg"), o.optInt("id"), o.optBoolean("running"), o.optString("state"), o.optString("title"),
            (0 until fs.length()).map { fs.getJSONObject(it) }.map { Field(it.optString("key"), it.optString("value")) },
            (0 until ac.length()).map { ac.getJSONObject(it) }.map { Action(it.optString("id"), it.optString("kind"), it.optString("label")) },
            o.optLong("generated"))
    }.getOrNull()

    /** Set by an app: its live card (null = nothing to say). Runs on the door's thread, off the main thread. */
    @Volatile var producer: ((Context) -> Card?)? = null
    /** Set by an app: runs the action with this id, true when it was one of the card's actions. */
    @Volatile var actor: ((Context, String) -> Boolean)? = null

    /** What the door answers for `card`: the producer's card, else an honest not-running card saying the app has no producer. */
    fun answer(ctx: Context): String {
        val c = runCatching { producer?.invoke(ctx) }.getOrNull()
            ?: Card(ctx.packageName, ctx.packageName, 0, false, NO_STATUS, "", emptyList(), emptyList(), System.currentTimeMillis())
        return toJson(c).toString()
    }

    /** What the door answers for `act`: `ok` or `unknown`. */
    fun act(ctx: Context, id: String): String = if (runCatching { actor?.invoke(ctx, id) }.getOrNull() == true) "ok\n" else "unknown\n"

    /** The SuperApp's side: ask [pkg] for its card over the fleet door. Blocking, call off the main thread. Null = no door, no answer or a version skew (the caller falls back). */
    fun ask(ctx: Context, pkg: String, timeoutMs: Long = 2_500L): Card? {
        if (!FleetIpc.hasDoor(ctx, pkg)) return null
        val r = FleetIpc.call(ctx, pkg, "$GROUP/$OP_CARD", timeoutMs = timeoutMs, httpFallback = false)
        // #2101 an app whose door has no producer (or whose producer failed) answers [NO_STATUS]: that is "I cannot say", never "not running"
        // (Cloud C3 Webserver had the door and no producer, Cloud Mail's producer failed: both read "App not running" while running)
        return if (r.ok) parse(r.body)?.takeIf { it.state != NO_STATUS } else null
    }

    /** Run [id] in [pkg] over the door; true when the app said ok. */
    fun send(ctx: Context, pkg: String, id: String, timeoutMs: Long = 4_000L): Boolean =
        FleetIpc.call(ctx, pkg, "$GROUP/$OP_ACT", mapOf("id" to id), timeoutMs, httpFallback = false).let { it.ok && it.body.trim() == "ok" }
}

/** Registers `background/card` and `background/act` on the fleet IPC door from a provider's onCreate (like [UnreadReportProvider]). Not exported. */
class BackgroundStatusProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        AppDebugServer.route(BackgroundStatus.GROUP, listOf(
            AppDebugServer.Op(BackgroundStatus.OP_CARD, "", "the app's own background card: running, state, the card fields and actions (#2101)"),
            AppDebugServer.Op(BackgroundStatus.OP_ACT, "id", "run one of the card's actions by id (#2101)"),
        )) { op, q ->
            when (op) {
                BackgroundStatus.OP_CARD -> BackgroundStatus.answer(app)
                BackgroundStatus.OP_ACT -> BackgroundStatus.act(app, q["id"].orEmpty())
                else -> null
            }
        }
        return true
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
