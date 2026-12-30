package com.diegonmarcos.superapp.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One attachment of a message: a file on the phone (copied under the app's cache or files dir, never the picked URI). */
data class AiAttachment(val id: String, val name: String, val mime: String, val path: String, val bytes: Long) {
    val image: Boolean get() = mime.startsWith("image/")
    val text: Boolean get() = mime.startsWith("text/") || mime in AiMime.TEXT_MIMES
    val file: AiFile get() = aiFile(path)

    fun toJson(): JsonObject = buildJsonObject { put("id", id); put("name", name); put("mime", mime); put("path", path); put("bytes", bytes) }

    companion object {
        fun fromJson(o: JsonObject) = AiAttachment(o.getString("id"), o.optString("name"), o.optString("mime"), o.getString("path"), o.optLong("bytes"))
        fun list(a: JsonArray?): List<AiAttachment> = a?.mapNotNull { it as? JsonObject }?.map(::fromJson).orEmpty()
    }
}

/** The attachment as the wire carries it: OpenAI-style content parts (text, image_url, file); plain text when nothing but text is attached. */
object AiAttachWire {
    const val MAX_TEXT = 60_000

    fun dataUrl(mime: String, bytes: ByteArray): String = "data:$mime;base64," + aiBase64(bytes)

    /** [text] with its [atts]: a string when no part is needed, else the content array. [read] gives a file's bytes (null = unreadable): a String or a JsonArray. */
    fun content(text: String, atts: List<AiAttachment>, read: (AiAttachment) -> ByteArray?): Any {
        if (atts.isEmpty()) return text
        val inline = StringBuilder(text)
        val parts = ArrayList<JsonObject>()
        for (a in atts) {
            val b = read(a)
            when {
                b == null -> inline.append("\n[attached: ").append(a.name).append(" (unreadable)]")
                a.image -> parts.add(buildJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", dataUrl(a.mime, b)) } })
                a.mime == "application/pdf" -> parts.add(buildJsonObject { put("type", "file"); putJsonObject("file") { put("filename", a.name); put("file_data", dataUrl(a.mime, b)) } })
                a.text -> inline.append("\n\n[file ").append(a.name).append("]\n").append(b.decodeToString().take(MAX_TEXT))
                else -> inline.append("\n[attached: ").append(a.name).append(" (").append(a.mime).append(", ").append(b.size).append(" bytes)]")
            }
        }
        if (parts.isEmpty()) return inline.toString()
        return JsonArray(listOf(buildJsonObject { put("type", "text"); put("text", inline.toString()) }) + parts)
    }
}

/** Images a model returned: the data URL or https URL of `message.images[]`, decoded and written under a directory the app owns. */
object AiImages {
    /** (mime, bytes) of a base64 data URL; null for anything else. */
    fun decodeDataUrl(url: String): Pair<String, ByteArray>? {
        val u = url.trim()
        if (!u.startsWith("data:")) return null
        val comma = u.indexOf(',')
        if (comma < 0) return null
        val head = u.substring(5, comma)
        if (!head.endsWith(";base64")) return null
        val mime = head.substringBefore(';').ifEmpty { return null }
        val bytes = runCatching { aiMimeDecode(u.substring(comma + 1)) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return mime to bytes
    }

    /** The mime of image bytes by their first bytes; null when they are not a known image. */
    fun sniff(b: ByteArray): String? = when {
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "image/png"
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
        b.size > 12 && b.decodeToString(0, 4) == "RIFF" && b.decodeToString(8, 12) == "WEBP" -> "image/webp"
        b.size > 6 && b.decodeToString(0, 4) == "GIF8" -> "image/gif"
        else -> null
    }

    fun extension(mime: String): String = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "png"
    }

    /** The images of a chat-completions message: `images[].image_url.url` (OpenRouter), or `images[].url`; and `content` parts of type image_url. */
    fun urls(message: JsonObject?): List<String> {
        if (message == null) return emptyList()
        val out = ArrayList<String>()
        message.arrayOrNull("images")?.let { a ->
            for (e in a) {
                val o = e as? JsonObject ?: continue
                val u = o.optObject("image_url")?.optString("url").orEmpty().ifEmpty { o.optString("url") }
                if (u.isNotBlank()) out.add(u)
            }
        }
        message.arrayOrNull("content")?.let { a ->
            for (e in a) {
                val o = e as? JsonObject ?: continue
                if (o.optString("type") == "image_url") o.optObject("image_url")?.optString("url")?.takeIf { it.isNotBlank() }?.let(out::add)
            }
        }
        return out.distinct()
    }

    fun download(url: String): ByteArray? = aiDownload(url)
}

/** Writes the images of an answer into [dir] and returns them as attachments; [download] fetches an https URL (blocking). */
class AiImageStore(private val dir: AiFile, private val download: (String) -> ByteArray? = AiImages::download) {
    fun save(url: String): AiAttachment? {
        val decoded = AiImages.decodeDataUrl(url)
            ?: (if (url.startsWith("https://")) download(url)?.let { b -> (AiImages.sniff(b) ?: return null) to b } else null)
            ?: return null
        val (mime, bytes) = decoded
        aiMakeDirs(dir)
        val id = aiUuid()
        val f = aiFileIn(dir, "ai-image-" + id.take(8) + "." + AiImages.extension(mime))
        aiWriteBytes(f, bytes)
        return AiAttachment(id, aiFileName(f), mime, aiFilePath(f), bytes.size.toLong())
    }
}

/** A file's media type and safe name, the same on the phone and on the web. */
internal object AiMime {
    val TEXT_MIMES = setOf("application/json", "application/xml", "application/x-yaml", "application/javascript", "application/x-sh", "application/sql", "application/toml")

    private val BY_EXT = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif", "heic" to "image/heic",
        "pdf" to "application/pdf", "txt" to "text/plain", "md" to "text/markdown", "csv" to "text/csv", "html" to "text/html", "json" to "application/json",
        "xml" to "application/xml", "yaml" to "application/x-yaml", "yml" to "application/x-yaml", "log" to "text/plain", "kt" to "text/plain", "py" to "text/plain",
        "js" to "text/plain", "sh" to "application/x-sh", "mp3" to "audio/mpeg", "wav" to "audio/wav", "mp4" to "video/mp4",
    )

    /** The mime of a file: the one the provider declared, else by extension, else octet-stream. */
    fun mimeOf(name: String, declared: String?): String =
        declared?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: BY_EXT[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

    fun safeName(n: String): String = n.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "file" }
}
