package com.diegonmarcos.cloudbrowser.offline

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Browser's own sections of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the site mirrors, one line per
 * mirrored site marked pinned or not, and the offline copies, one line per saved copy. Folders are only walked, read-only, off the
 * main thread; nothing here opens web-core's SiteMirrorStore.cache (that call drops the v1 folder).
 */
object BrowserCacheDetails {
    const val MIRRORS: String = "site-mirrors"
    const val OFFLINE: String = "offline-copies"

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(MIRRORS, "Site mirrors", "Each mirrored site: its offline copy on disk; a pinned site is served from it first and never expires.", CacheLoader { c ->
                mirrors(File(app.filesDir, "site-cache-v2"), runCatching { SiteOffline.pinned(app) }.getOrDefault(emptyList()), c)
            }),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(OFFLINE, "Offline copies", "Each saved page or site (MHTML archives).", CacheLoader { c ->
                CacheFolderWalk.scan(File(app.filesDir, "offline"), emptySet(), c)
            }),
        )
    }

    /** The mirror folder's sites (one folder per host), each named "<host> · pinned" when a pin names that host. */
    fun mirrors(root: File, pinned: List<String>, cancelled: () -> Boolean = { false }): CacheReading {
        val r = CacheFolderWalk.scan(root, emptySet(), cancelled)
        val hosts = pinned.map { hostOf(it) }.toSet()
        val kids = r.children.map { k -> if (k.name != CacheFolderWalk.LOOSE && hostOf(k.name) in hosts) k.copy(name = k.name + " · pinned") else k }
        return r.copy(children = kids)
    }

    private fun hostOf(s: String): String =
        s.trim().substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.").lowercase().replace(Regex("[^a-z0-9._-]"), "_")
}
