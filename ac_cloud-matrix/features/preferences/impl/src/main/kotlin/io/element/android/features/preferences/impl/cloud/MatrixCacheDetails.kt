package io.element.android.features.preferences.impl.cloud

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import io.element.android.features.preferences.impl.R
import java.io.File
import java.util.function.BooleanSupplier

/**
 * #2030 Cloud Matrix's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the media caches, one line per
 * folder with size, file count and newest date. Each account's session cache (cache/<uuid>: the Rust SDK event and media cache),
 * Coil's image cache, the temporary media, the upload staging, voice recordings and edited images. Measured by CacheDetailScan
 * (test/test-cache-details-2030.sh). Registered when Settings opens the fleet Configs.
 */
object MatrixCacheDetails {
    const val MEDIA: String = "media"
    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** The line labels, from values/ and values-es/ strings. */
    class Labels(val session: String, val images: String, val temp: String, val uploads: String, val voice: String, val edited: String)

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        val cache = app.cacheDir
        val labels = Labels(
            app.getString(R.string.cloud_cache_detail_session), app.getString(R.string.cloud_cache_detail_images),
            app.getString(R.string.cloud_cache_detail_temp), app.getString(R.string.cloud_cache_detail_uploads),
            app.getString(R.string.cloud_cache_detail_voice), app.getString(R.string.cloud_cache_detail_edited),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(
                MEDIA, app.getString(R.string.cloud_cache_detail_media_title), app.getString(R.string.cloud_cache_detail_media_note),
                CacheLoader { c -> media(cache, labels, c) },
            ),
        )
    }

    fun roots(cache: File, labels: Labels): List<CacheDetailScan.Root> {
        val out = ArrayList<CacheDetailScan.Root>()
        cache.listFiles()?.filter { it.isDirectory && UUID.matches(it.name) }?.sortedBy { it.name }?.forEach {
            out += CacheDetailScan.Root(labels.session + " · " + it.name.take(8), it)
        }
        out += CacheDetailScan.Root(labels.images, File(cache, "image_cache"))
        out += CacheDetailScan.Root(labels.temp, File(cache, "temp"))
        out += CacheDetailScan.Root(labels.uploads, File(cache, "uploads"))
        out += CacheDetailScan.Root(labels.voice, File(cache, "voice_recordings"))
        out += CacheDetailScan.Root(labels.edited, File(cache, "edited-media"))
        return out
    }

    fun media(cache: File, labels: Labels, cancelled: () -> Boolean = { false }): CacheReading {
        val entries = CacheDetailScan.folders(roots(cache, labels), BooleanSupplier { cancelled() })
        val t = CacheDetailScan.total(entries)
        return CacheReading(t[0], t[1], t[2], entries.map { CacheChild(it.name, it.bytes, it.files, it.newest) })
    }
}
