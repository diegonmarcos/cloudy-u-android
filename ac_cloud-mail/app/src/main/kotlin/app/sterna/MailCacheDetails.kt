package app.sterna

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Mail's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): what keeps mail readable offline.
 * One line per file of the Rust mail core's store (mail.db, its WAL and SHM: the messages with their prefetched bodies) and one
 * line for the offline attachments and inline images. Files and folders are only measured; the store is never opened here.
 */
object MailCacheDetails {
    const val OFFLINE: String = "offline-mail"

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(OFFLINE, "Offline mail", "The mail store with every message and its prefetched body, and the attachments kept for offline reading.", CacheLoader { c ->
                offline(File(app.filesDir, "mail-core"), File(app.filesDir, "offline-attachments"), c)
            }),
        )
    }

    fun offline(store: File, attachments: File, cancelled: () -> Boolean = { false }): CacheReading {
        val files = store.listFiles().orEmpty().filter { it.isFile }.map { CacheChild("mail store · " + it.name, it.length(), 1, it.lastModified()) }
        val att = CacheFolderWalk.scan(attachments, emptySet(), cancelled)
        val kids = (files + listOfNotNull(att.takeIf { it.files > 0 }?.let { CacheChild("offline attachments", it.bytes, it.files, it.newest) }))
            .sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }
}
