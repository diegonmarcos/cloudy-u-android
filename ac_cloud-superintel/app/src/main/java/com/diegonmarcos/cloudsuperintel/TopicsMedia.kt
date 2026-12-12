package com.diegonmarcos.cloudsuperintel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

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
        while (w / (s * 2) >= max || h / (s * 2) >= max) s *= 2
        return if (maxOf(w, h) > max) maxOf(s, 1) else 1
    }

    /** The image in [bytes] decoded with its longest side near [max]; null when it is not an image. */
    fun decode(bytes: ByteArray, max: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize(o.outWidth, o.outHeight, max) })
    }.getOrNull()

    /** [bytes] written to the app's cache for the player (cache/topics-preview/, one file at a time); null on failure. */
    fun cacheFile(ctx: Context, f: ChatFile, bytes: ByteArray): File? = runCatching {
        val dir = File(ctx.cacheDir, "topics-preview").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        File(dir, f.name.replace(Regex("[^\\w.\\- ]+"), "_").ifEmpty { "media" }).also { it.writeBytes(bytes) }
    }.getOrNull()
}
