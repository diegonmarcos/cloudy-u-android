package com.diegonmarcos.superapp.vcard

/** One code of a card's back: [value] is what it encodes, [text] what Copy takes, [file] its name in the download-all zip. */
data class VCardCode(val section: String, val label: String, val value: String, val text: String, val file: String)

/** Every code of [card]: the whole contact first (under Contact), then one per entry, in the card's order. */
fun codes(card: VCard): List<VCardCode> {
    val all = listOf(VCardCode(card.sections.firstOrNull()?.id.orEmpty(), "vCard", card.vcf, card.vcf, "")) +
        card.entries.map { VCardCode(it.section, title(it.label), if (it.kind == "address" || it.link.isBlank()) it.value else it.link, it.value, "") } +
        card.identity?.docs.orEmpty().map { VCardCode("document", it.label, it.value, it.value, "") }   // #2515 an ID card's documents
    return all.mapIndexed { i, c -> c.copy(file = "qr-" + (i + 1).toString().padStart(2, '0') + "-" + slug(c.label) + ".png") }
}

/** A row label (EMAIL) as a code is named (Email); a name of its own (WhatsApp) stays. */
private fun title(s: String) = if (s == s.uppercase()) s.lowercase().replaceFirstChar { it.uppercase() } else s

private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "code" }

fun fileStem(card: VCard) = "vcard-" + card.id

/** A code as a PNG: black modules on white, [scale] pixels a module, the four-module quiet zone. */
fun qrPng(text: String, scale: Int = 8): ByteArray {
    val m = QrCode.matrix(text)
    val side = (m.size + 8) * scale
    return png(side, side) { x, y ->
        val mx = x / scale - 4
        val my = y / scale - 4
        if (mx in m.indices && my in m.indices && m[my][mx]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
}

/** An RGBA PNG with stored (uncompressed) deflate blocks: the same bytes on both targets, no codec needed. */
fun png(width: Int, height: Int, argb: (x: Int, y: Int) -> Int): ByteArray {
    val raw = ByteArray(height * (width * 4 + 1))
    var i = 0
    for (y in 0 until height) {
        raw[i++] = 0
        for (x in 0 until width) {
            val p = argb(x, y)
            raw[i++] = (p shr 16).toByte(); raw[i++] = (p shr 8).toByte(); raw[i++] = p.toByte(); raw[i++] = (p ushr 24).toByte()
        }
    }
    val z = Bytes()
    z.byte(0x78); z.byte(0x01)
    var at = 0
    do {
        val n = minOf(65535, raw.size - at)
        z.byte(if (at + n == raw.size) 1 else 0); z.le16(n); z.le16(n.inv())
        z.add(raw, at, n)
        at += n
    } while (at < raw.size)
    var a = 1
    var b = 0
    for (v in raw) { a = (a + (v.toInt() and 0xFF)) % 65521; b = (b + a) % 65521 }
    z.be32((b shl 16) or a)
    val out = Bytes()
    for (v in intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) out.byte(v)
    fun chunk(type: String, data: ByteArray) {
        out.be32(data.size)
        val body = type.encodeToByteArray() + data
        out.add(body); out.be32(crc32(body))
    }
    val head = Bytes().apply { be32(width); be32(height); byte(8); byte(6); byte(0); byte(0); byte(0) }
    chunk("IHDR", head.toByteArray()); chunk("IDAT", z.toByteArray()); chunk("IEND", ByteArray(0))
    return out.toByteArray()
}

/** A zip of stored entries, names in UTF-8. */
fun zip(files: List<Pair<String, ByteArray>>): ByteArray {
    val out = Bytes()
    val directory = Bytes()
    for ((name, data) in files) {
        val n = name.encodeToByteArray()
        val crc = crc32(data)
        val offset = out.size
        fun Bytes.common() { le16(20); le16(0x0800); le16(0); le16(0); le16(0x21); le32(crc); le32(data.size); le32(data.size); le16(n.size); le16(0) }
        out.le32(0x04034b50); out.common(); out.add(n); out.add(data)
        directory.le32(0x02014b50); directory.le16(20); directory.common(); directory.le16(0); directory.le16(0); directory.le16(0); directory.le32(0); directory.le32(offset); directory.add(n)
    }
    val start = out.size
    out.add(directory.toByteArray())
    out.le32(0x06054b50); out.le16(0); out.le16(0); out.le16(files.size); out.le16(files.size); out.le32(directory.size); out.le32(start); out.le16(0)
    return out.toByteArray()
}

/** The download-all zip: contact.vcf, every code as a PNG, and the card sides that were drawn. */
fun cardZip(card: VCard, sides: List<Pair<String, ByteArray>>): ByteArray =
    zip(listOf("contact.vcf" to card.vcf.encodeToByteArray()) + codes(card).map { it.file to qrPng(it.value) } + sides)

private fun crc32(data: ByteArray): Int {
    var c = -1
    for (v in data) {
        c = c xor (v.toInt() and 0xFF)
        repeat(8) { c = (c ushr 1) xor (0xEDB88320.toInt() and -(c and 1)) }
    }
    return c.inv()
}

private class Bytes {
    private var buf = ByteArray(1024)
    var size = 0
        private set
    private fun room(n: Int) { if (size + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + n)) }
    fun byte(v: Int) { room(1); buf[size++] = v.toByte() }
    fun add(a: ByteArray, from: Int = 0, n: Int = a.size) { room(n); a.copyInto(buf, size, from, from + n); size += n }
    fun le16(v: Int) { byte(v); byte(v shr 8) }
    fun le32(v: Int) { le16(v); le16(v shr 16) }
    fun be32(v: Int) { byte(v ushr 24); byte(v shr 16); byte(v shr 8); byte(v) }
    fun toByteArray() = buf.copyOf(size)
}
