package com.mattermost.rnbeta

import android.content.Context
import android.util.Base64
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File
import java.util.function.BooleanSupplier

/**
 * #2030 Cloud Chat's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the media caches, one line per
 * folder with size, file count and newest date. The files of each server (cacheDirectory/<server>/Files, the server named from
 * its folder), the image cache of expo-image and the share staging. Measured by CacheDetailScan (test/test-cache-details-2030.sh).
 */
object ChatCacheDetails {
    const val MEDIA: String = "media"

    /** The line labels, from values/ and values-es/ strings. */
    class Labels(val files: String, val images: String, val share: String)

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        val cache = app.cacheDir
        val labels = Labels(app.getString(R.string.cache_detail_server_files), app.getString(R.string.cache_detail_images), app.getString(R.string.cache_detail_share))
        FleetCacheDetails.register(
            FleetCacheDetail(
                MEDIA, app.getString(R.string.cache_detail_media_title), app.getString(R.string.cache_detail_media_note),
                CacheLoader { c -> media(cache, labels, c) },
            ),
        )
    }

    fun roots(cache: File, labels: Labels): List<CacheDetailScan.Root> {
        val out = ArrayList<CacheDetailScan.Root>()
        cache.listFiles()?.filter { File(it, "Files").isDirectory }?.sortedBy { it.name }?.forEach {
            out += CacheDetailScan.Root(labels.files + " · " + serverName(it.name), File(it, "Files"))
        }
        out += CacheDetailScan.Root(labels.images, File(cache, "image_manager_disk_cache"))
        out += CacheDetailScan.Root(labels.share, File(cache, "mmShare"))
        return out
    }

    /** The server a folder belongs to: its name is the server URL in URL-safe base64 (app/utils/file urlSafeBase64Encode). */
    fun serverName(dir: String): String = runCatching {
        String(Base64.decode(dir, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    }.getOrNull()?.takeIf { it.startsWith("http") } ?: dir

    fun media(cache: File, labels: Labels, cancelled: () -> Boolean = { false }): CacheReading {
        val entries = CacheDetailScan.folders(roots(cache, labels), BooleanSupplier { cancelled() })
        val t = CacheDetailScan.total(entries)
        return CacheReading(t[0], t[1], t[2], entries.map { CacheChild(it.name, it.bytes, it.files, it.newest) })
    }
}
