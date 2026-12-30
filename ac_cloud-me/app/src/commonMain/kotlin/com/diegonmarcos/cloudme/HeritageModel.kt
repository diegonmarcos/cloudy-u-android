package com.diegonmarcos.cloudme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2467 Pers > Profiles > Heritage: the family-tree document and its two drawings. The document stays the JSON it was read as
 * (`{activeFamilyId, trees:{id:{name, focusId, people, families}}}`), so a key this build does not know survives every edit.
 * The values are public: they are read at run time from cloud-me-pub-shared heritage.data.json, never packed into the build.
 */
data class HeritagePerson(val id: String, val json: JsonObject) {
    val firstName get() = json.str("firstName")
    val name get() = json.str("name")
    val female get() = json.str("gender") == "F"
    val alive get() = json.str("alive") == "true"
    val birthYear get() = json.str("birthYear").trim()
    val deathYear get() = json.str("deathYear").trim()
    val birthCity get() = json.str("birthCity").trim()
    val birthCountry get() = json.str("birthCountry")
    val deathCity get() = json.str("deathCity").trim()
    val deathCountry get() = json.str("deathCountry")
    val citizenships get() = json.list("citizenships").map { it.text }
    val unknownAncestor get() = json.str("isUnknownAncestor") == "true"
    val notes get() = json.str("notes")
    val label get() = name.ifEmpty { firstName }.ifEmpty { id }
    val short get() = firstName.ifEmpty { name }
}

@OptIn(ExperimentalSerializationApi::class)
private val PRETTY = Json { prettyPrint = true; prettyPrintIndent = "  " }

fun prettyJson(e: JsonElement): String = PRETTY.encodeToString(JsonElement.serializer(), e)

data class HeritageFamily(val id: String, val father: String?, val mother: String?, val children: List<String>)

/** What the person sheet edits. */
data class HeritageEdit(
    val firstName: String, val name: String, val female: Boolean, val alive: Boolean, val birthYear: String, val deathYear: String,
    val birthCity: String, val birthCountry: String, val deathCity: String, val deathCountry: String, val citizenships: String, val notes: String,
) {
    companion object {
        fun of(p: HeritagePerson) = HeritageEdit(
            p.firstName, p.name, p.female, p.alive, p.birthYear, p.deathYear, p.birthCity, p.birthCountry, p.deathCity, p.deathCountry,
            p.citizenships.joinToString(", "), p.notes,
        )
    }
}

private fun obj(vararg pairs: Pair<String, JsonElement>) = JsonObject(linkedMapOf(*pairs))
private fun s(v: String) = JsonPrimitive(v)
private fun strings(v: List<String>) = JsonArray(v.map(::s))
private fun JsonObject.with(vararg pairs: Pair<String, JsonElement>) = JsonObject(LinkedHashMap<String, JsonElement>(this).also { it.putAll(pairs) })
private fun JsonObject.without(key: String) = JsonObject(LinkedHashMap<String, JsonElement>(this).also { it.remove(key) })
private fun JsonObject.child(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
private fun newId(prefix: String) = prefix + Random.nextLong(1L shl 40).toString(36)

private fun newPerson(id: String, first: String, name: String, female: Boolean) = obj(
    "id" to s(id), "firstName" to s(first), "name" to s(name), "gender" to s(if (female) "F" else "M"), "alive" to JsonPrimitive(true),
    "birthYear" to s(""), "deathYear" to s(""), "birthCity" to s(""), "birthCountry" to s(""), "deathCity" to s(""), "deathCountry" to s(""),
    "citizenships" to JsonArray(emptyList()), "isUnknownAncestor" to JsonPrimitive(false), "notes" to s(""),
)

private fun familyJson(id: String, father: String?, mother: String?, children: List<String>) = obj(
    "id" to s(id), "father" to (father?.let(::s) ?: JsonNull), "mother" to (mother?.let(::s) ?: JsonNull), "children" to strings(children),
)

/** The added person and the document holding them. */
data class HeritageAdded(val doc: HeritageDoc, val id: String)

class HeritageDoc private constructor(val root: JsonObject) {
    private val trees get() = root.child("trees")
    val activeId: String get() = root.str("activeFamilyId")
    private val tree get() = trees.child(activeId)
    val familyNames: List<Pair<String, String>> get() = trees.map { (id, t) -> id to (t as? JsonObject)?.str("name").orEmpty().ifEmpty { id } }
    val focusId: String get() = tree.str("focusId")
    val people: Map<String, HeritagePerson> by lazy {
        tree.child("people").entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to HeritagePerson(k, it) } }.toMap(LinkedHashMap())
    }
    val families: List<HeritageFamily> by lazy {
        tree.child("families").entries.mapNotNull { (k, v) ->
            (v as? JsonObject)?.let { f -> HeritageFamily(k, f.str("father").ifEmpty { null }, f.str("mother").ifEmpty { null }, f.list("children").map { it.text }) }
        }
    }

    fun person(id: String?): HeritagePerson? = id?.let { people[it] }
    fun parentFamily(id: String): HeritageFamily? = families.firstOrNull { id in it.children }
    fun spouseFamilies(id: String): List<HeritageFamily> = families.filter { it.father == id || it.mother == id }

    fun encode(): String = prettyJson(root)

    private fun inTree(change: (JsonObject) -> JsonObject) = HeritageDoc(root.with("trees" to trees.with(activeId to change(tree))))
    private fun putPerson(id: String, p: JsonObject) = inTree { it.with("people" to it.child("people").with(id to p)) }
    private fun putFamily(f: HeritageFamily) = inTree {
        val old = it.child("families").child(f.id)
        it.with("families" to it.child("families").with(f.id to JsonObject(old + familyJson(f.id, f.father, f.mother, f.children))))
    }

    fun switchFamily(id: String) = HeritageDoc(root.with("activeFamilyId" to s(id)))
    fun focus(id: String) = inTree { it.with("focusId" to s(id)) }

    fun newFamily(): HeritageDoc {
        val fid = newId("fam_")
        val pid = newId("p_")
        val t = obj(
            "id" to s(fid), "name" to s("New Family ${trees.size + 1}"), "focusId" to s(pid),
            "people" to obj(pid to newPerson(pid, "Founder", "Family Founder", false)), "families" to JsonObject(emptyMap()),
        )
        return HeritageDoc(root.with("activeFamilyId" to s(fid), "trees" to trees.with(fid to t)))
    }

    fun addParent(childId: String, female: Boolean): HeritageAdded {
        val id = newId("p_")
        val role = if (female) "Mother" else "Father"
        val base = parentFamily(childId) ?: HeritageFamily(newId("f_"), null, null, listOf(childId))
        val fam = if (female) base.copy(mother = id) else base.copy(father = id)
        return HeritageAdded(putPerson(id, newPerson(id, role, "New $role", female)).putFamily(fam), id)
    }

    fun addSpouse(of: String): HeritageAdded {
        val female = person(of)?.female != true
        val id = newId("p_")
        val fam = HeritageFamily(newId("f_"), if (female) of else id, if (female) id else of, emptyList())
        return HeritageAdded(putPerson(id, newPerson(id, "Spouse", "New Spouse", female)).putFamily(fam), id)
    }

    fun addChild(of: String): HeritageAdded {
        val id = newId("p_")
        val female = person(of)?.female == true
        val fam = spouseFamilies(of).firstOrNull() ?: HeritageFamily(newId("f_"), of.takeIf { !female }, of.takeIf { female }, emptyList())
        return HeritageAdded(putPerson(id, newPerson(id, "Child", "New Child", false)).putFamily(fam.copy(children = fam.children + id)), id)
    }

    /** Null for the focus person, who cannot be deleted; a family left with nobody goes with them. */
    fun delete(id: String): HeritageDoc? {
        if (id == focusId) return null
        return inTree { t ->
            val fams = LinkedHashMap<String, JsonElement>()
            for ((k, v) in t.child("families")) {
                val f = v as? JsonObject ?: continue
                val father = f.str("father").takeIf { it.isNotEmpty() && it != id }
                val mother = f.str("mother").takeIf { it.isNotEmpty() && it != id }
                val children = f.list("children").map { it.text }.filter { it != id }
                if (father != null || mother != null || children.isNotEmpty()) fams[k] = JsonObject(f + familyJson(f.str("id").ifEmpty { k }, father, mother, children))
            }
            t.with("people" to t.child("people").without(id), "families" to JsonObject(fams))
        }
    }

    fun save(id: String, e: HeritageEdit): HeritageDoc {
        val old = person(id)?.json ?: return this
        val first = e.firstName.trim().ifEmpty { "Unknown" }
        return putPerson(
            id,
            old.with(
                "firstName" to s(first), "name" to s(e.name.trim().ifEmpty { first }), "gender" to s(if (e.female) "F" else "M"),
                "alive" to JsonPrimitive(e.alive), "birthYear" to s(e.birthYear.trim()), "deathYear" to s(if (e.alive) "" else e.deathYear.trim()),
                "birthCity" to s(e.birthCity.trim()), "birthCountry" to s(e.birthCountry.trim().uppercase()),
                "deathCity" to s(if (e.alive) "" else e.deathCity.trim()), "deathCountry" to s(if (e.alive) "" else e.deathCountry.trim().uppercase()),
                "citizenships" to strings(e.citizenships.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }),
                "isUnknownAncestor" to JsonPrimitive(false), "notes" to s(e.notes.trim()),
            ),
        )
    }

    companion object {
        const val SCHEMA = "heritage"

        /** [mine] (the phone's document) over the newly read [theirs]: what the phone changed since [base] stays, all else follows. */
        fun merge(base: HeritageDoc?, mine: HeritageDoc, theirs: HeritageDoc): HeritageDoc =
            HeritageDoc(mergeJson(base?.root, mine.root, theirs.root) as JsonObject)

        /** Three-way merge, null being "absent". Lists (children, citizenships) merge as sets; a value both changed stays the phone's. */
        private fun mergeJson(base: JsonElement?, mine: JsonElement?, theirs: JsonElement?): JsonElement? = when {
            mine == base -> theirs
            theirs == base || theirs == mine -> mine
            mine is JsonObject && theirs is JsonObject -> JsonObject(
                LinkedHashMap<String, JsonElement>().also { out ->
                    for (k in theirs.keys + mine.keys) mergeJson((base as? JsonObject)?.get(k), mine[k], theirs[k])?.let { out[k] = it }
                },
            )
            mine is JsonArray && theirs is JsonArray -> {
                val old: List<JsonElement> = (base as? JsonArray) ?: emptyList()
                JsonArray(theirs.filterNot { it in old && it !in mine } + mine.filter { it !in old && it !in theirs })
            }
            else -> mine
        }

        /** The first family of a phone that has none: the empty state's "New family". */
        fun blank(): HeritageDoc = HeritageDoc(obj("schema" to s(SCHEMA), "activeFamilyId" to s(""), "trees" to JsonObject(emptyMap()))).newFamily()

        /** Reads [text] as the attachment's normalizeData does; throws with the reason when it is not a family document. */
        fun parse(text: String): HeritageDoc {
            val raw = parseJson(text) as? JsonObject
            val rawTrees = raw?.get("trees") as? JsonObject
            require(raw != null && rawTrees != null && rawTrees.isNotEmpty()) { "JSON must have activeFamilyId and trees" }
            require(raw.str("schema").let { it.isEmpty() || it == SCHEMA }) { "schema is '${raw.str("schema")}', expected '$SCHEMA'" }
            val trees = rawTrees.mapValues { (k, v) ->
                val t = v as? JsonObject
                require(t != null) { "tree $k is not an object" }
                val people = t.child("people")
                require(people.isNotEmpty()) { "tree $k has no people" }
                val families = (t["families"] as? JsonArray)?.let { a -> JsonObject(a.filterIsInstance<JsonObject>().associateBy { it.str("id") }) } ?: t.child("families")
                val focus = listOf(t.str("focusId"), t.str("rootId")).firstOrNull { it in people } ?: people.keys.first()
                t.with("id" to s(k), "name" to s(t.str("name").ifEmpty { k }), "focusId" to s(focus), "people" to people, "families" to families)
            }
            val active = raw.str("activeFamilyId").takeIf { it in trees } ?: trees.keys.first()
            return HeritageDoc(raw.with("activeFamilyId" to s(active), "trees" to JsonObject(trees)))
        }
    }
}

// ---- helpers shared by the drawings ----

fun isoToFlag(iso: String): String {
    val c = iso.trim().uppercase()
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return ""
    // regional indicator symbols U+1F1E6.., as UTF-16 pairs
    return c.map { "" + '\uD83C' + (0xDDE6 + (it - 'A')).toChar() }.joinToString("")
}

fun flags(codes: List<String>): String = codes.joinToString("") { isoToFlag(it) }

fun initials(p: HeritagePerson): String {
    val clean = p.short.replace(Regex("<[^>]*>"), "").trim()
    if (clean.isEmpty()) return "P"
    val parts = clean.split(Regex("\\s+"))
    return (if (parts.size > 1) "${parts[0][0]}${parts[1][0]}" else clean.take(2)).uppercase()
}

fun truncate(s: String, n: Int) = if (s.length > n) s.take(n - 1) + "…" else s

/** The path from the focus to every ancestor ("F", "FM", ...) and the families on the way. */
data class HeritagePedigree(val paths: Map<String, String>, val families: Set<String>)

fun pedigree(doc: HeritageDoc): HeritagePedigree {
    val paths = LinkedHashMap<String, String>()
    val fams = HashSet<String>()
    fun up(id: String?, path: String, seen: Set<String>) {
        if (id == null || id in seen || doc.person(id) == null) return
        paths[id] = path
        val pf = doc.parentFamily(id) ?: return
        fams += pf.id
        up(pf.father, path + "F", seen + id)
        up(pf.mother, path + "M", seen + id)
    }
    up(doc.focusId, "", emptySet())
    return HeritagePedigree(paths, fams)
}

data class Hsl(val h: Float, val s: Float, val l: Float)

private fun hexToHsl(hex: String): Hsl {
    val v = hex.removePrefix("#").toLongOrNull(16) ?: 0x0ea5e9
    val r = ((v shr 16) and 255) / 255f
    val g = ((v shr 8) and 255) / 255f
    val b = (v and 255) / 255f
    val mx = maxOf(r, g, b)
    val mn = minOf(r, g, b)
    val l = (mx + mn) / 2
    if (mx == mn) return Hsl(0f, 0f, l * 100)
    val d = mx - mn
    val sat = if (l > 0.5f) d / (2 - mx - mn) else d / (mx + mn)
    val hue = when (mx) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
    return Hsl(hue * 60, sat * 100, l * 100)
}

/** The father / mother branch shade of a pedigree path; the focus itself is amber. */
fun branchShade(path: String, father: String, mother: String): Hsl {
    if (path.isEmpty()) return Hsl(38f, 92f, 54f)
    val base = hexToHsl(if (path[0] == 'M') mother else father)
    var dl = 0f
    var ds = 0f
    var dh = 0f
    for (i in 1 until path.length) {
        val w = 1f / 1.6f.pow(i - 1)
        if (path[i] == 'F') { dl -= 12 * w; ds += 5 * w; dh -= 4 * w } else { dl += 12 * w; ds -= 4 * w; dh += 4 * w }
    }
    return Hsl(
        (base.h + dh.coerceIn(-14f, 14f) + 360) % 360,
        (base.s + ds).coerceIn(40f, 96f),
        (base.l.coerceIn(46f, 62f) + dl).coerceIn(35f, 80f),
    )
}

// ---- tree layout ----

const val CARD_W = 174f
const val CARD_H = 142f
private const val H_GAP = 18f
private const val SIB_GAP = 24f
private const val V_GAP = 196f
private const val PAD = 90f

/** [x] is the card's centre, [y] its top. */
data class Pt(val x: Float, val y: Float)

data class HeritageEdge(val couple: Boolean, val father: String?, val mother: String?, val child: String?, val family: String, val collateral: Boolean = false)

data class TreeLayout(val nodes: Map<String, Pt>, val edges: List<HeritageEdge>, val width: Float, val height: Float)

/** The attachment's zero-overlap layout: ancestors as a pyramid above the focus, descendants below, siblings right, collaterals left. */
fun treeLayout(doc: HeritageDoc): TreeLayout {
    val focus = doc.focusId
    if (doc.person(focus) == null) return TreeLayout(emptyMap(), emptyList(), 0f, 0f)
    val pos = LinkedHashMap<String, Pt>()
    val edges = ArrayList<HeritageEdge>()
    fun has(id: String?) = doc.person(id) != null

    fun widthUp(id: String, seen: Set<String>): Float {
        if (id in seen || !has(id)) return 0f
        val pf = doc.parentFamily(id)
        if (pf == null || (!has(pf.father) && !has(pf.mother))) return CARD_W
        val nv = seen + id
        val fw = pf.father?.takeIf { has(it) }?.let { widthUp(it, nv) } ?: 0f
        val mw = pf.mother?.takeIf { has(it) }?.let { widthUp(it, nv) } ?: 0f
        return max(CARD_W, if (fw > 0 && mw > 0) fw + H_GAP + mw else if (fw > 0) fw else mw)
    }

    fun placeUp(id: String, cx: Float, y: Float, seen: Set<String>) {
        if (id in seen || !has(id)) return
        val nv = seen + id
        if (id !in pos) pos[id] = Pt(cx, y)
        val pf = doc.parentFamily(id) ?: return
        val f = pf.father?.takeIf { has(it) }
        val m = pf.mother?.takeIf { has(it) }
        val py = y - V_GAP
        if (f != null && m != null) {
            val fw = widthUp(f, nv)
            val mw = widthUp(m, nv)
            val left = cx - (fw + H_GAP + mw) / 2
            placeUp(f, left + fw / 2, py, nv)
            placeUp(m, left + fw + H_GAP + mw / 2, py, nv)
            edges += HeritageEdge(true, f, m, null, pf.id)
            edges += HeritageEdge(false, f, m, id, pf.id)
        } else {
            placeUp(f ?: m ?: return, cx, py, nv)
            edges += HeritageEdge(false, f, m, id, pf.id)
        }
    }

    fun widthDown(id: String, seen: Set<String>): Float {
        if (id in seen || !has(id)) return 0f
        var nv = seen + id
        val sf = doc.spouseFamilies(id).firstOrNull() ?: return CARD_W
        val sp = if (sf.father == id) sf.mother else sf.father
        val couple = sp != null && has(sp) && sp !in nv
        val coupleW = if (couple) CARD_W * 2 + H_GAP else CARD_W
        if (couple && sp != null) nv = nv + sp
        val kids = sf.children.filter { has(it) && it !in nv }
        if (kids.isEmpty()) return coupleW
        var sum = SIB_GAP * (kids.size - 1)
        for (k in kids) sum += widthDown(k, nv)
        return max(coupleW, sum)
    }

    fun placeDown(id: String, cx: Float, y: Float, seen: Set<String>) {
        if (id in seen || !has(id)) return
        var nv = seen + id
        val sf = doc.spouseFamilies(id).firstOrNull()
        val sp = sf?.let { if (it.father == id) it.mother else it.father }
        if (sf != null && sp != null && has(sp) && sp !in pos) {
            nv = nv + sp
            val left = if (sf.father == id) id else sp
            val right = if (sf.father == id) sp else id
            if (left !in pos) pos[left] = Pt(cx - (CARD_W + H_GAP) / 2, y)
            if (right !in pos) pos[right] = Pt(cx + (CARD_W + H_GAP) / 2, y)
            edges += HeritageEdge(true, sf.father, sf.mother, null, sf.id)
        } else if (id !in pos) pos[id] = Pt(cx, y)
        if (sf == null) return
        val kids = sf.children.filter { has(it) && it !in pos && it !in nv }
        if (kids.isEmpty()) return
        val ws = kids.map { widthDown(it, nv) }
        var cur = cx - (ws.sum() + SIB_GAP * (kids.size - 1)) / 2
        kids.forEachIndexed { i, k ->
            placeDown(k, cur + ws[i] / 2, y + V_GAP, nv)
            edges += HeritageEdge(false, sf.father, sf.mother, k, sf.id)
            cur += ws[i] + SIB_GAP
        }
    }

    // A) the focus and the whole ancestor pyramid
    placeUp(focus, 0f, 0f, emptySet())
    // B) the focus's spouse and descendants
    doc.spouseFamilies(focus).firstOrNull()?.let { sf ->
        val sp = if (sf.father == focus) sf.mother else sf.father
        var union = 0f
        if (sp != null && has(sp) && sp !in pos) {
            pos[sp] = Pt(CARD_W + H_GAP, 0f)
            edges += HeritageEdge(true, sf.father, sf.mother, null, sf.id)
            union = (CARD_W + H_GAP) / 2
        }
        val kids = sf.children.filter { has(it) && it !in pos }
        if (kids.isNotEmpty()) {
            val ws = kids.map { widthDown(it, pos.keys.toSet()) }
            var cur = union - (ws.sum() + SIB_GAP * (kids.size - 1)) / 2
            kids.forEachIndexed { i, k ->
                placeDown(k, cur + ws[i] / 2, V_GAP, pos.keys.toSet())
                edges += HeritageEdge(false, sf.father, sf.mother, k, sf.id)
                cur += ws[i] + SIB_GAP
            }
        }
    }
    // C) the focus's siblings, right of the focus
    doc.parentFamily(focus)?.let { pf ->
        val sibs = pf.children.filter { it != focus && has(it) && it !in pos }
        if (sibs.isNotEmpty()) {
            var rightEdge = 0f
            for (pt in pos.values) if (abs(pt.y) < 10) rightEdge = max(rightEdge, pt.x + CARD_W / 2)
            var cur = rightEdge + SIB_GAP
            for (sid in sibs) {
                val w = widthDown(sid, pos.keys.toSet())
                placeDown(sid, cur + w / 2, 0f, pos.keys.toSet())
                edges += HeritageEdge(false, pf.father, pf.mother, sid, pf.id)
                cur += w + SIB_GAP
            }
        }
    }
    // D) the collateral branches of every ancestor union, left of the pyramid
    for (aid in pedigree(doc).paths.keys) {
        if (aid == focus) continue
        val pf = doc.parentFamily(aid) ?: continue
        val others = pf.children.filter { it != aid && has(it) && it !in pos }
        if (others.isEmpty()) continue
        val childY = pos[aid]?.y ?: 0f
        var minLeft = Float.MAX_VALUE
        for (pt in pos.values) minLeft = min(minLeft, pt.x - CARD_W / 2)
        var right = minLeft - SIB_GAP * 2.2f
        for (cid in others.asReversed()) {
            val w = widthDown(cid, pos.keys.toSet())
            placeDown(cid, right - w / 2, childY, pos.keys.toSet())
            edges += HeritageEdge(false, pf.father, pf.mother, cid, pf.id, collateral = true)
            right -= w + SIB_GAP * 1.5f
        }
    }
    // E) people linked to nobody above
    var maxRight = pos.values.maxOf { it.x + CARD_W / 2 }
    for (id in doc.people.keys) if (id !in pos) {
        maxRight += SIB_GAP + CARD_W
        pos[id] = Pt(maxRight - CARD_W / 2, 0f)
    }
    val minX = pos.values.minOf { it.x - CARD_W / 2 }
    val maxX = pos.values.maxOf { it.x + CARD_W / 2 }
    val minY = pos.values.minOf { it.y }
    val maxY = pos.values.maxOf { it.y + CARD_H }
    val nodes = pos.mapValues { (_, p) -> Pt(p.x - minX + PAD, p.y - minY + PAD) }
    return TreeLayout(nodes, edges, maxX - minX + PAD * 2, maxY - minY + PAD * 2)
}

// ---- fan layout ----

const val FAN_START = -200f
const val FAN_SPAN = 220f
val FAN_RINGS = listOf(0f to 84f, 84f to 160f, 160f to 236f, 236f to 314f, 314f to 394f, 394f to 476f, 476f to 558f)

/** Ahnentafel slots (1 = focus, 2n = father, 2n+1 = mother) up to [generations]. */
fun fanSlots(doc: HeritageDoc, generations: Int): Map<Int, String> {
    val slots = LinkedHashMap<Int, String>()
    fun fill(id: String?, ahn: Int, g: Int, seen: Set<String>) {
        if (id == null || g > generations || id in seen || doc.person(id) == null) return
        slots[ahn] = id
        val pf = doc.parentFamily(id) ?: return
        fill(pf.father, ahn * 2, g + 1, seen + id)
        fill(pf.mother, ahn * 2 + 1, g + 1, seen + id)
    }
    fill(doc.focusId, 1, 1, emptySet())
    return slots
}

fun ahnPath(ahn: Int): String {
    var c = ahn
    var p = ""
    while (c > 1) { p = (if (c % 2 == 0) "F" else "M") + p; c /= 2 }
    return p
}

/** The slot under a point [r] from the centre at [deg] (atan2 degrees), or null outside the drawn fan. */
fun fanHit(r: Float, deg: Float, generations: Int): Int? {
    if (r <= FAN_RINGS[0].second) return 1
    val g = (2..generations).firstOrNull { r > FAN_RINGS[it - 1].first && r <= FAN_RINGS[it - 1].second } ?: return null
    val rel = ((deg - FAN_START) % 360 + 360) % 360
    if (rel >= FAN_SPAN) return null
    val count = 1 shl (g - 1)
    return count + (rel / (FAN_SPAN / count)).toInt().coerceAtMost(count - 1)
}
