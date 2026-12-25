package com.diegonmarcos.cloudcalc.sound

/** 16-bit PCM WAV, mono out; mono or stereo in (stereo is averaged). Nothing else is accepted. */
object Wav {
    fun encode(pcm: ShortArray, sampleRate: Int): ByteArray {
        val data = pcm.size * 2
        val b = ByteArray(44 + data)
        var at = 0
        fun text(t: String) = t.forEach { b[at++] = it.code.toByte() }
        fun le(v: Int, n: Int) = repeat(n) { b[at++] = (v ushr (8 * it)).toByte() }
        text("RIFF"); le(36 + data, 4); text("WAVE")
        text("fmt "); le(16, 4); le(1, 2); le(1, 2); le(sampleRate, 4)
        le(sampleRate * 2, 4); le(2, 2); le(16, 2)
        text("data"); le(data, 4)
        pcm.forEach { le(it.toInt(), 2) }
        return b
    }

    data class Audio(val sampleRate: Int, val pcm: ShortArray)

    /** The audio, or IllegalArgumentException naming why the bytes are not a WAV this reads. */
    fun decode(bytes: ByteArray): Audio {
        fun tag(at: Int) = CharArray(4) { (bytes[at + it].toInt() and 0xFF).toChar() }.concatToString()
        fun short(at: Int): Short = ((bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() shl 8)).toShort()
        fun int(at: Int): Int = (short(at).toInt() and 0xFFFF) or (short(at + 2).toInt() shl 16)
        require(bytes.size >= 12 && tag(0) == "RIFF" && tag(8) == "WAVE") { "not a RIFF/WAVE file" }
        var at = 12
        var channels = 0; var rate = 0; var bits = 0; var format = 0
        while (at + 8 <= bytes.size) {
            val id = tag(at); val len = int(at + 4)
            require(len >= 0 && at + 8 + len <= bytes.size) { "chunk $id runs past the end of the file" }
            if (id == "fmt ") {
                format = short(at + 8).toInt(); channels = short(at + 10).toInt()
                rate = int(at + 12); bits = short(at + 22).toInt()
            } else if (id == "data") {
                require(format == 1 && bits == 16) { "only 16-bit PCM is read (format $format, $bits bits)" }
                require(channels == 1 || channels == 2) { "only mono or stereo is read ($channels channels)" }
                val frames = len / (2 * channels)
                val pcm = ShortArray(frames) { i ->
                    var s = 0
                    for (c in 0 until channels) s += short(at + 8 + (i * channels + c) * 2)
                    (s / channels).toShort()
                }
                return Audio(rate, pcm)
            }
            at += 8 + len + (len and 1)
        }
        throw IllegalArgumentException("no data chunk")
    }
}

/** RFC 4180 CSV: a header and rows, a field quoted only when it must be. */
object Csv {
    fun write(header: List<String>, rows: List<List<Any?>>): String = buildString {
        append(header.joinToString(",") { field(it) }).append("\r\n")
        rows.forEach { r -> append(r.joinToString(",") { field(it) }).append("\r\n") }
    }

    private fun field(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Double -> if (v.isNaN()) "" else v.toString()
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}
