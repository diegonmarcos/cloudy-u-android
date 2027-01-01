package com.diegonmarcos.cloudsuperintel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/* #2490 Android's halves of [TopicsMedia] (src/commonMain): the bitmap decoder and the player's cache file. */

/** The image in [bytes] decoded with its longest side near [max]; null when it is not an image. */
fun TopicsMedia.decode(bytes: ByteArray, max: Int): Bitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    if (o.outWidth <= 0 || o.outHeight <= 0) return null
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize(o.outWidth, o.outHeight, max) })
}.getOrNull()

/** [bytes] written to the app's cache for the player (cache/topics-preview/, one file at a time); null on failure. */
fun TopicsMedia.cacheFile(ctx: Context, f: ChatFile, bytes: ByteArray): File? = runCatching {
    val dir = File(ctx.cacheDir, "topics-preview").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    File(dir, f.name.replace(Regex("[^\\w.\\- ]+"), "_").ifEmpty { "media" }).also { it.writeBytes(bytes) }
}.getOrNull()
