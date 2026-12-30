package com.diegonmarcos.cloudcanvas.board

import com.diegonmarcos.cloudcanvas.json.jsonObjectOf
import com.diegonmarcos.cloudcanvas.json.obj
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The board's document (#1787, #2490): the Kotlin port of Quickdraw's store (MIT, Copyright (c) 2026 Quickdraw contributors). A flat map
 * of records (shapes and image assets) that emits diffs; undo and redo replay them. The snapshot format is the engine's own,
 * {document: {store: {<id>: record}}}, so every board saved by the web page opens unchanged, and every field this code does not know is
 * carried in `extra` and written back.
 */

sealed interface Record {
    val id: String
}

/** A shape's properties. A null field was absent in the record and stays absent. */
data class Props(
    val pts: List<Double>? = null,
    val color: String? = null,
    val size: String? = null,
    val dash: String? = null,
    val fill: String? = null,
    val font: String? = null,
    val done: Boolean? = null,
    val isPen: Boolean? = null,
    val dx: Double? = null,
    val dy: Double? = null,
    val bend: Double? = null,
    val geo: String? = null,
    val w: Double? = null,
    val h: Double? = null,
    val text: String? = null,
    val label: String? = null,
    val labelSize: String? = null,
    val labelScale: Double? = null,
    val scale: Double? = null,
    val autosize: Boolean? = null,
    val align: String? = null,
    val assetId: String? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
)

data class Shape(
    override val id: String,
    val type: String,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val rot: Double = 0.0,
    val z: Double = 0.0,
    val props: Props = Props(),
    val typeName: String = "shape",
    val extra: Map<String, JsonElement> = emptyMap(),
) : Record

data class Asset(override val id: String, val src: String, val w: Double, val h: Double, val extra: Map<String, JsonElement> = emptyMap()) : Record

object BoardCodec {
    private val SHAPE_KEYS = setOf("id", "typeName", "type", "x", "y", "rot", "z", "props")
    private val ASSET_KEYS = setOf("id", "typeName", "src", "w", "h")
    private val PROP_KEYS = setOf(
        "pts", "color", "size", "dash", "fill", "font", "done", "isPen", "dx", "dy", "bend", "geo", "w", "h", "text", "label", "labelSize",
        "labelScale", "scale", "autosize", "align", "assetId",
    )

    private fun JsonObject.number(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.content?.toDoubleOrNull()
    private fun JsonObject.string(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.flag(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()

    /** A field this code types but whose value has another type is kept as it was. */
    private fun rest(o: JsonObject, known: Set<String>, parsed: Set<String>): Map<String, JsonElement> = o.filter { (k, _) -> k !in known || k !in parsed }

    fun record(o: JsonObject): Record? {
        val id = o.string("id") ?: return null
        if (o.string("typeName") == "asset") return Asset(id, o.string("src") ?: "", o.number("w") ?: 0.0, o.number("h") ?: 0.0, o.filterKeys { it !in ASSET_KEYS })
        val p = o.obj("props") ?: JsonObject(emptyMap())
        val parsed = HashSet<String>()
        fun <T> take(k: String, v: T?): T? { if (v != null) parsed += k; return v }
        val pts = take("pts", (p["pts"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0 })
        val props = Props(
            pts, take("color", p.string("color")), take("size", p.string("size")), take("dash", p.string("dash")), take("fill", p.string("fill")),
            take("font", p.string("font")), take("done", p.flag("done")), take("isPen", p.flag("isPen")), take("dx", p.number("dx")),
            take("dy", p.number("dy")), take("bend", p.number("bend")), take("geo", p.string("geo")), take("w", p.number("w")), take("h", p.number("h")),
            take("text", p.string("text")), take("label", p.string("label")), take("labelSize", p.string("labelSize")), take("labelScale", p.number("labelScale")),
            take("scale", p.number("scale")), take("autosize", p.flag("autosize")), take("align", p.string("align")), take("assetId", p.string("assetId")),
        )
        return Shape(
            id, o.string("type") ?: "", o.number("x") ?: 0.0, o.number("y") ?: 0.0, o.number("rot") ?: 0.0, o.number("z") ?: 0.0,
            props.copy(extra = rest(p, PROP_KEYS, parsed)), o.string("typeName") ?: "shape", o.filterKeys { it !in SHAPE_KEYS },
        )
    }

    private fun num(v: Double): JsonPrimitive = if (v.isFinite() && v == v.toLong().toDouble() && abs(v) < 9e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)

    fun json(r: Record): JsonObject {
        val o = LinkedHashMap<String, JsonElement>()
        o["id"] = JsonPrimitive(r.id)
        when (r) {
            is Asset -> {
                o["typeName"] = JsonPrimitive("asset"); o["src"] = JsonPrimitive(r.src); o["w"] = num(r.w); o["h"] = num(r.h)
                o.putAll(r.extra)
            }
            is Shape -> {
                o["typeName"] = JsonPrimitive(r.typeName); o["type"] = JsonPrimitive(r.type)
                o["x"] = num(r.x); o["y"] = num(r.y); o["rot"] = num(r.rot); o["z"] = num(r.z)
                val p = LinkedHashMap<String, JsonElement>()
                val q = r.props
                fun s(k: String, v: String?) { if (v != null) p[k] = JsonPrimitive(v) }
                fun n(k: String, v: Double?) { if (v != null) p[k] = num(v) }
                fun b(k: String, v: Boolean?) { if (v != null) p[k] = JsonPrimitive(v) }
                q.pts?.let { pts -> p["pts"] = JsonArray(pts.map { num(it) }) }
                s("geo", q.geo); n("w", q.w); n("h", q.h); n("dx", q.dx); n("dy", q.dy); n("bend", q.bend); s("text", q.text); s("label", q.label)
                s("color", q.color); s("size", q.size); s("dash", q.dash); s("fill", q.fill); s("font", q.font); b("done", q.done); b("isPen", q.isPen)
                s("labelSize", q.labelSize); n("labelScale", q.labelScale); n("scale", q.scale); b("autosize", q.autosize); s("align", q.align)
                s("assetId", q.assetId)
                p.putAll(q.extra)
                o["props"] = JsonObject(p)
                o.putAll(r.extra)
            }
        }
        return JsonObject(o)
    }

    fun records(snapshot: String): List<Record> {
        val store = jsonObjectOf(snapshot).obj("document")?.obj("store") ?: return emptyList()
        return store.values.mapNotNull { (it as? JsonObject)?.let(::record) }
    }

    fun snapshot(records: Collection<Record>): String =
        JsonObject(mapOf("document" to JsonObject(mapOf("store" to JsonObject(records.associate { it.id to json(it) }))))).toString()
}

class Diff(
    val added: LinkedHashMap<String, Record> = LinkedHashMap(),
    val removed: LinkedHashMap<String, Record> = LinkedHashMap(),
    val updated: LinkedHashMap<String, Pair<Record, Record>> = LinkedHashMap(),
) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && updated.isEmpty()

    fun invert(): Diff = Diff(
        LinkedHashMap(removed), LinkedHashMap(added),
        LinkedHashMap<String, Pair<Record, Record>>().also { m -> updated.forEach { (k, v) -> m[k] = v.second to v.first } },
    )

    /** Both diffs applied in order, as one. */
    fun compose(b: Diff): Diff {
        val out = Diff(LinkedHashMap(added), LinkedHashMap(removed), LinkedHashMap(updated))
        for ((id, rec) in b.added) {
            val before = out.removed.remove(id)
            if (before != null) out.updated[id] = before to rec else out.added[id] = rec
        }
        for ((id, change) in b.updated) {
            val (from, to) = change
            when {
                id in out.added -> out.added[id] = to
                id in out.updated -> out.updated[id] = out.updated.getValue(id).first to to
                else -> out.updated[id] = from to to
            }
        }
        for ((id, rec) in b.removed) {
            when {
                out.added.remove(id) != null -> {}
                id in out.updated -> out.removed[id] = out.updated.remove(id)!!.first
                else -> out.removed[id] = rec
            }
        }
        return out
    }
}

class BoardDocument {
    private val records = LinkedHashMap<String, Record>()
    private val undos = ArrayList<Diff>()
    private val redos = ArrayList<Diff>()
    private var batch: Diff? = null
    private var tx: Diff? = null
    private var replaying = false

    /** Called after every transaction that changed something; `user` is false for a loaded document. */
    var onChange: (user: Boolean) -> Unit = {}

    operator fun get(id: String): Record? = records[id]
    fun shape(id: String): Shape? = records[id] as? Shape
    fun asset(id: String): Asset? = records[id] as? Asset
    fun has(id: String): Boolean = id in records
    val size: Int get() = records.size
    fun ids(): List<String> = records.keys.toList()
    fun all(): List<Record> = records.values.toList()
    fun shapes(): List<Shape> = records.values.filterIsInstance<Shape>()

    fun transact(user: Boolean = true, block: () -> Unit) {
        if (tx != null) { block(); return }
        val diff = Diff()
        tx = diff
        try {
            block()
        } finally {
            tx = null
            if (!diff.isEmpty) {
                if (user && !replaying) {
                    val b = batch
                    if (b != null) batch = b.compose(diff) else push(diff)
                    redos.clear()
                }
                onChange(user)
            }
        }
    }

    private fun push(d: Diff) {
        undos.add(d)
        if (undos.size > HISTORY) undos.removeAt(0)
    }

    fun put(rec: Record, user: Boolean = true) = transact(user) {
        val prev = records[rec.id]
        records[rec.id] = rec
        val d = tx!!
        if (prev != null) {
            when {
                rec.id in d.added -> d.added[rec.id] = rec
                rec.id in d.updated -> d.updated[rec.id] = d.updated.getValue(rec.id).first to rec
                else -> d.updated[rec.id] = prev to rec
            }
        } else {
            val before = d.removed.remove(rec.id)
            if (before != null) d.updated[rec.id] = before to rec else d.added[rec.id] = rec
        }
    }

    fun update(id: String, change: (Shape) -> Shape) {
        val s = shape(id) ?: return
        put(change(s))
    }

    fun remove(ids: Collection<String>, user: Boolean = true) = transact(user) {
        for (id in ids.toList()) {
            val prev = records.remove(id) ?: continue
            val d = tx!!
            when {
                d.added.remove(id) != null -> {}
                id in d.updated -> d.removed[id] = d.updated.remove(id)!!.first
                else -> d.removed[id] = prev
            }
        }
    }

    private fun apply(diff: Diff) = transact {
        diff.added.values.forEach { put(it) }
        diff.updated.values.forEach { put(it.second) }
        remove(diff.removed.keys)
    }

    /** A gesture (a stroke, a drag, a text edit) between these two undoes as one. */
    fun beginBatch() { if (batch == null) batch = Diff() }

    fun endBatch() {
        val b = batch
        batch = null
        if (b != null && !b.isEmpty) { push(b); redos.clear() }
    }

    val canUndo: Boolean get() = undos.isNotEmpty()
    val canRedo: Boolean get() = redos.isNotEmpty()

    fun undo() {
        endBatch()
        val d = undos.removeLastOrNull() ?: return
        redos.add(d)
        replaying = true
        try { apply(d.invert()) } finally { replaying = false }
    }

    fun redo() {
        val d = redos.removeLastOrNull() ?: return
        undos.add(d)
        replaying = true
        try { apply(d) } finally { replaying = false }
    }

    fun snapshot(): String = BoardCodec.snapshot(records.values)

    /** Replaces the whole document: not undoable, and the history of the old one is dropped. */
    fun load(snapshot: String?) {
        val loaded = snapshot?.let { BoardCodec.records(it) } ?: emptyList()
        transact(user = false) {
            remove(ids(), user = false)
            loaded.forEach { put(it, user = false) }
        }
        undos.clear(); redos.clear(); batch = null
    }

    fun clear() = remove(ids())
    fun maxZ(): Double = shapes().fold(0.0) { z, s -> maxOf(z, s.z) }
    fun minZ(): Double = shapes().fold(0.0) { z, s -> minOf(z, s.z) }

    companion object {
        const val HISTORY = 256
        private var seq = 0

        /** A record id that no other call, board or device produces again. */
        fun newId(prefix: String = "shape"): String =
            prefix + ":" + Random.nextLong(0, Long.MAX_VALUE).toString(36) + (seq++ % 1296).toString(36).padStart(2, '0')
    }
}
