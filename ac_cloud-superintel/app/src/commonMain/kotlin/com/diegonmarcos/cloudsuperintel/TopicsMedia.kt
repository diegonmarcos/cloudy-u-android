package com.diegonmarcos.cloudsuperintel

/**
 * #2103 P5 MEDIA of an attachment: what kind it is (image, video, audio, anything else), how an image is decoded at a bounded size, and
 * where the in-app player reads a video or an audio file from (the app's cache, replaced per file, never Downloads).
 */
object TopicsMedia {
    const val IMAGE = "image"
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val OTHER = "other"
    /** An image up to this size is drawn inline in its message (a larger one previews on a tap). */
    const val INLINE_MAX = 1_048_576L

    /** Pure: the kind from the type the server gave, else from the name's extension. */
    fun kind(mime: String, name: String): String {
        val m = mime.lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            m.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic") -> IMAGE
            m.startsWith("video/") || ext in setOf("mp4", "webm", "mkv", "3gp", "mov") -> VIDEO
            m.startsWith("audio/") || ext in setOf("mp3", "ogg", "oga", "opus", "m4a", "aac", "wav", "flac") -> AUDIO
            else -> OTHER
        }
    }

    fun glyph(kind: String): String = when (kind) {
        IMAGE -> "🖼"; VIDEO -> "🎬"; AUDIO -> "🎵"; else -> "📎"
    }

    /** Pure: the power-of-two sample size that brings [w] x [h] to at most [max] on its longest side. */
    fun sampleSize(w: Int, h: Int, max: Int): Int {
        var s = 1
        while (maxOf(w, h) / s > max) s *= 2
        return s
    }
}
