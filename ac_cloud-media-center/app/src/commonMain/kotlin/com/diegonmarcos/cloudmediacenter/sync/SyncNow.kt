package com.diegonmarcos.cloudmediacenter.sync

import com.diegonmarcos.cloudmediacenter.DataRepo
import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.PageJson
import com.diegonmarcos.cloudmediacenter.store.AppStore
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock

/** The tracks of the local collection, for matching. */
fun localTracks(data: MusicData): List<SyncTrack> = data.sections.flatMap { s -> s.folders.flatMap { f -> f.playlists.flatMap { it.items } } }
    .map { SyncTrack(it.getOrElse(0) { "" }, it.getOrElse(1) { "" }) }

/** One sync with the stored choices; the result is kept. */
suspend fun syncNow(platform: AppPlatform, repo: DataRepo, parsed: ParsedSources): SyncLibrary {
    val store = AppStore(platform)
    var local = emptyList<SyncTrack>()
    repo.load("music") { text -> local = localTracks(PageJson.decodeFromString(MusicData.serializer(), text)) }
    val backend = parsed.backend(store.text("cmc_apify.backend")) ?: error("no Apify backend is declared")
    val deps = SyncDeps(
        platform.http, store::secret, backend, store.text("cmc_apify.self.url"),
        store.text("cmc_cloudflare.mode") == "rest", store.text("cmc_cloudflare.worker_url"),
    )
    val library = syncAll(parsed.decl, store.choices(), deps, local, FleetClock.nowMs())
    store.saveLibrary(library)
    store.saveSchedule(store.schedule().copy(last = library.updated))
    return library
}
