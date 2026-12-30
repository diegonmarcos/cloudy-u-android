package com.diegonmarcos.superapp.contacts

import kotlin.math.abs
import kotlin.math.sin

/**
 * Folds RawContacts from every source (device, Gmail, LinkedIn, Instagram,
 * …) into one [Person] per real-world identity. Two RawContacts are the
 * same person when they share a normalized email, a normalized phone, or a
 * normalized name — see [keysFor]. This is a union-find over those keys,
 * not pairwise comparison: an import can be a few thousand rows, and
 * O(n²) contact matching is exactly the kind of thing that turns "tap
 * import" into a multi-second freeze. Each key (email/phone/name) maps to
 * one union-find root, so two contacts merge in ~O(α(n)) the moment they
 * share any key, however many rows sit between them in the input list.
 *
 * Merge keys are intentionally coarse (bare name matches!) because this is
 * a personal contacts hub fed by exports the user themselves curated, not
 * a general-purpose entity-resolution system — false merges are rare in
 * that setting and a wrongly-split person is more annoying day to day than
 * a wrongly-joined one (fixing a split means hunting for the second card;
 * a bad join is at worst a stray phone number on the right person).
 */
object MergeEngine {

    fun merge(raw: List<RawContact>): List<Person> {
        if (raw.isEmpty()) return emptyList()

        val parent = IntArray(raw.size) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != c) {
                val next = parent[c]
                parent[c] = r
                c = next
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }

        val keyToIndex = HashMap<String, Int>()
        raw.forEachIndexed { i, c ->
            for (key in keysFor(c)) {
                val existing = keyToIndex[key]
                if (existing == null) keyToIndex[key] = i else union(i, existing)
            }
        }

        val groups = LinkedHashMap<Int, MutableList<RawContact>>()
        raw.forEachIndexed { i, c -> groups.getOrPut(find(i)) { ArrayList() }.add(c) }

        // a contact with no name, phone or email has no merge key: it is told apart by its source's own id, else its place in that source
        val place = HashMap<String, Int>()
        val fallback = raw.map { c -> place.getOrElse(c.source) { 0 }.let { n -> place[c.source] = n + 1; if (c.rawId.isEmpty()) "index:${c.source}:$n" else "raw:${c.source}:${c.rawId}" } }

        return groups.entries
            .map { (root, members) -> buildPerson(members, fallback[root]) }
            .sortedBy { it.name.lowercase() }
    }

    /** Normalized email(s), normalized phone(s), and normalized name — the
     *  union-find keys for one RawContact. A blank/empty key never
     *  participates (an empty name must not glue every nameless import
     *  row into one giant person). */
    private fun keysFor(c: RawContact): List<String> {
        val keys = ArrayList<String>()
        c.emails.forEach { e -> normalizeEmail(e)?.let { keys.add("email:$it") } }
        c.phones.forEach { p -> normalizePhone(p)?.let { keys.add("phone:$it") } }
        normalizeName(c.name)?.let { keys.add("name:$it") }
        return keys
    }

    private fun normalizeEmail(e: String): String? =
        e.trim().lowercase().takeIf { it.isNotEmpty() }

    /** Digits only; when there are at least 9 digits, key on the LAST 9 so
     *  "+33 6 12 34 56 78" and "0612345678" (same French mobile, one with
     *  a country code, one with a domestic trunk prefix) collide. Shorter
     *  numbers (extensions, partial entries) are compared exactly instead
     *  — truncating those to "last 9" would make unrelated short numbers
     *  collide instead of matching nothing. */
    private fun normalizePhone(p: String): String? {
        val digits = p.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        return if (digits.length >= 9) digits.takeLast(9) else digits
    }

    private fun normalizeName(n: String): String? =
        n.trim().lowercase().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }

    private fun buildPerson(members: List<RawContact>, fallback: String): Person {
        val name = members.map { it.name }.filter { it.isNotBlank() }
            .maxByOrNull { it.length } ?: ""
        val org = members.map { it.org }.firstOrNull { it.isNotBlank() } ?: ""
        val title = members.map { it.title }.firstOrNull { it.isNotBlank() } ?: ""

        val phones = LinkedHashMap<String, String>() // normalized -> first raw spelling
        val emails = LinkedHashMap<String, String>()
        val urls = LinkedHashSet<String>()
        val handles = LinkedHashMap<String, String>()
        val sources = LinkedHashSet<String>()

        members.forEach { c ->
            sources.add(c.source)
            c.phones.forEach { p -> normalizePhone(p)?.let { phones.getOrPut(it) { p } } }
            c.emails.forEach { e -> normalizeEmail(e)?.let { emails.getOrPut(it) { e } } }
            urls.addAll(c.urls)
            c.handles.forEach { (k, v) -> handles.getOrPut(k) { v } }
        }

        val idSeed = members.flatMap { keysFor(it) }.distinct().sorted().joinToString("|")
        val id = md5Hex(idSeed.ifEmpty { fallback }).take(12)

        return Person(
            id = id,
            name = name,
            org = org,
            title = title,
            sources = sources.sorted(),
            phones = phones.values.toList(),
            emails = emails.values.toList(),
            urls = urls.toList(),
            handles = handles,
        )
    }

    /** MD5 as hex, in common code: the id keys the saved group assignments, so it must stay what java.security.MessageDigest gave. */
    internal fun md5Hex(s: String): String {
        val input = s.encodeToByteArray()
        val blocks = (input.size + 8) / 64 + 1
        val data = input.copyOf(blocks * 64)
        data[input.size] = 0x80.toByte()
        val bits = input.size.toLong() * 8
        for (i in 0 until 8) data[data.size - 8 + i] = (bits ushr (8 * i)).toByte()
        val shifts = intArrayOf(7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21)
        val k = IntArray(64) { (abs(sin(it + 1.0)) * 4294967296.0).toLong().toInt() }
        val h = intArrayOf(0x67452301, 0xefcdab89.toInt(), 0x98badcfe.toInt(), 0x10325476)
        for (block in 0 until blocks) {
            val m = IntArray(16) { w -> (0 until 4).fold(0) { acc, i -> acc or ((data[block * 64 + w * 4 + i].toInt() and 0xff) shl (8 * i)) } }
            var a = h[0]
            var b = h[1]
            var c = h[2]
            var d = h[3]
            for (i in 0 until 64) {
                val f: Int
                val g: Int
                when (i / 16) {
                    0 -> { f = (b and c) or (b.inv() and d); g = i }
                    1 -> { f = (d and b) or (d.inv() and c); g = (5 * i + 1) % 16 }
                    2 -> { f = b xor c xor d; g = (3 * i + 5) % 16 }
                    else -> { f = c xor (b or d.inv()); g = (7 * i) % 16 }
                }
                val next = b + (a + f + k[i] + m[g]).rotateLeft(shifts[(i / 16) * 4 + i % 4])
                a = d
                d = c
                c = b
                b = next
            }
            h[0] += a
            h[1] += b
            h[2] += c
            h[3] += d
        }
        return h.joinToString("") { word -> (0 until 4).joinToString("") { ((word ushr (8 * it)) and 0xff).toString(16).padStart(2, '0') } }
    }
}
