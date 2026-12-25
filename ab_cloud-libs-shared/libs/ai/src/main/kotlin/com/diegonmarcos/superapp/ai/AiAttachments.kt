package com.diegonmarcos.superapp.ai

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Importing, capturing, saving and sharing attachments on the phone. The picked URI is copied at once; a chip and a sent message hold the copy. */
object AiAttachments {
    const val DIR = "ai-attach"
    const val IMAGES = "ai-images"
    const val AUTHORITY_SUFFIX = ".aifiles"
    val TEXT_MIMES: Set<String> get() = AiMime.TEXT_MIMES

    /** The mime of a file: the one the provider declared, else by extension, else octet-stream. */
    fun mimeOf(name: String, declared: String?): String = AiMime.mimeOf(name, declared)

    fun safeName(n: String): String = AiMime.safeName(n)

    /** Blocking: copies [uri] under the cache dir; a file over [maxBytes] is refused with a Failure naming its size. */
    fun import(ctx: Context, uri: Uri, maxBytes: Long): Result<AiAttachment> = runCatching {
        val r = ctx.contentResolver
        var name = uri.lastPathSegment.orEmpty()
        r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst() && c.getColumnIndex(OpenableColumns.DISPLAY_NAME) >= 0) name = c.getString(0) ?: name }
        name = safeName(name)
        val dir = File(ctx.cacheDir, DIR).also { it.mkdirs() }
        val id = UUID.randomUUID().toString()
        val f = File(dir, id.take(8) + "-" + name)
        var total = 0L
        (r.openInputStream(uri) ?: error("cannot open $name")).use { input ->
            f.outputStream().use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) { out.close(); f.delete(); error("$name is larger than ${maxBytes / 1_000_000} MB") }
                    out.write(buf, 0, n)
                }
            }
        }
        AiAttachment(id, name, mimeOf(name, r.getType(uri)), f.path, total)
    }

    /** A camera shot: the temp file the camera app writes and the content URI it is handed. */
    class Capture(val file: File, val uri: Uri)

    fun capture(ctx: Context): Capture {
        val dir = File(ctx.cacheDir, DIR).also { it.mkdirs() }
        val f = File(dir, "camera-" + System.currentTimeMillis() + ".jpg")
        return Capture(f, uri(ctx, f))
    }

    /** The captured file as an attachment, or null when the camera wrote nothing. */
    fun fromCapture(c: Capture): AiAttachment? =
        if (c.file.exists() && c.file.length() > 0) AiAttachment(UUID.randomUUID().toString(), c.file.name, "image/jpeg", c.file.path, c.file.length()) else null

    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + AUTHORITY_SUFFIX, f)

    fun imageStore(ctx: Context) = AiImageStore(File(ctx.filesDir, IMAGES))

    /** Saves an image into the gallery's Pictures/AI (no permission from Android 10); returns where, or null when it failed. */
    fun saveToGallery(ctx: Context, a: AiAttachment): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, a.name)
                put(MediaStore.MediaColumns.MIME_TYPE, a.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AI")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: error("no gallery")
            (r.openOutputStream(u) ?: error("no gallery")).use { out -> a.file.inputStream().use { it.copyTo(out) } }
            v.clear()
            v.put(MediaStore.MediaColumns.IS_PENDING, 0)
            r.update(u, v, null, null)
            u.toString()
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: error("no storage")
            File(dir, a.name).also { a.file.copyTo(it, overwrite = true) }.path
        }
    }.getOrNull()

    /** The system share sheet for [a]. */
    fun share(ctx: Context, a: AiAttachment): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM, uri(ctx, a.file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** The provider the share sheet and the camera go through (its own class: an app's own FileProvider declaration never collides with it). */
class AiFileProvider : FileProvider()
