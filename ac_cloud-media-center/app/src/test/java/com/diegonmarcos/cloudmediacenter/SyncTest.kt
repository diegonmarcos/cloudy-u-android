package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.PageJson
import com.diegonmarcos.cloudmediacenter.pages.library
import com.diegonmarcos.cloudmediacenter.sync.Match
import com.diegonmarcos.cloudmediacenter.sync.SourceChoice
import com.diegonmarcos.cloudmediacenter.sync.SyncDeps
import com.diegonmarcos.cloudmediacenter.sync.SyncLibrary
import com.diegonmarcos.cloudmediacenter.sync.SyncPlaylist
import com.diegonmarcos.cloudmediacenter.sync.SyncTrack
import com.diegonmarcos.cloudmediacenter.sync.dueForSync
import com.diegonmarcos.cloudmediacenter.sync.effective
import com.diegonmarcos.cloudmediacenter.sync.isoMs
import com.diegonmarcos.cloudmediacenter.sync.matchPlaylist
import com.diegonmarcos.cloudmediacenter.sync.parseSources
import com.diegonmarcos.cloudmediacenter.sync.pinterest
import com.diegonmarcos.cloudmediacenter.sync.syncAll
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** #2526 playlist sync (#1469), with the services played by a fake: nothing here leaves the JVM. */
class SyncTest {
    private val parsed = parseSources(dataText("media-sources"))

    private class Fake(val replies: Map<String, String>) : FleetHttpEngine {
        val requests = mutableListOf<FleetRequest>()
        override suspend fun send(request: FleetRequest): FleetReply {
            requests += request
            val body = replies.entries.firstOrNull { request.url.startsWith(it.key) }?.value
            return if (body == null) FleetReply(401, "") else FleetReply(200, body)
        }
    }

    /** The fake never suspends, so the coroutine is done when startCoroutine returns. */
    private fun <T> run(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return checkNotNull(result).getOrThrow()
    }

    @Test
    fun theDeclarationParsesWholeWithoutAnError() {
        assertEquals(emptyList<String>(), parsed.errors)
        assertEquals(listOf("spotify", "youtube", "pinterest", "soundcloud", "deezer", "apple-music"), parsed.decl.sources.map { it.id })
        assertEquals(listOf("cloud", "selfhosted", "cloudflare", "headless"), parsed.decl.apify.backends.map { it.id })
        assertEquals("apify.token", parsed.backend("")?.tokenKey)
    }

    @Test
    fun aSourceRunsOnlyWhenItIsOnAndHasWhatItsMethodNeeds() {
        val spotify = parsed.decl.sources.first { it.id == "spotify" }
        assertEquals("off", effective(spotify, emptyMap()).blocked())
        assertEquals("", effective(spotify, mapOf("spotify" to SourceChoice(enabled = true))).blocked())
        val apify = effective(spotify, mapOf("spotify" to SourceChoice(enabled = true, method = "apify")))
        assertEquals("needs an actor and a URL", apify.blocked())
        assertEquals("apify/spotify-playlist-scraper", apify.actor)
    }

    @Test
    fun aDirectAndAnActorSourceSyncAndAFailureStopsNeither() {
        val http = Fake(
            mapOf(
                "https://api.spotify.com/v1/me/playlists" to """{"items":[{"id":"p1","name":"Mix","owner":{"display_name":"me"},"tracks":{"total":1}}]}""",
                "https://api.spotify.com/v1/playlists/p1/tracks" to """{"items":[{"track":{"id":"t1","name":"Song","duration_ms":200000,""" +
                    """"artists":[{"name":"A"},{"name":"B"}],"external_ids":{"isrc":"US-AB1-23-45678"},"album":{"name":"Al"}}}]}""",
                "https://api.apify.com/v2/acts/apify~apple-music-scraper/" to """[{"playlistName":"P","title":"One","artist":"X"}]""",
            ),
        )
        val choices = mapOf(
            "spotify" to SourceChoice(enabled = true),
            "youtube" to SourceChoice(enabled = true),
            "apple-music" to SourceChoice(enabled = true, ref = "https://example.invalid/p"),
        )
        val secrets = mapOf("spotify.token" to "tok-spotify", "youtube.token" to "tok-youtube", "apify.token" to "tok-apify")
        val deps = SyncDeps(http, { secrets[it].orEmpty() }, checkNotNull(parsed.backend("cloud")))
        val local = listOf(SyncTrack("Song", "A"))
        val library = run { syncAll(parsed.decl, choices, deps, local, 42) }
        assertEquals(mapOf("spotify" to true, "youtube" to false, "apple-music" to true), library.report.associate { it.id to it.ok })
        val mix = library.playlists.first { it.source == "spotify" }
        assertEquals(1, mix.matched)
        assertEquals("A, B", mix.items.single().artist)
        assertEquals("USAB12345678", mix.items.single().isrc)
        assertEquals("One", library.playlists.first { it.source == "apple-music" }.items.single().title)
        val run = http.requests.last()
        assertEquals("tok-apify", run.bearer)
        assertTrue(run.body.orEmpty().contains("https://example.invalid/p"))
    }

    @Test
    fun theMatcherIgnoresAccentsEditionsAndFeaturings() {
        assertEquals("cancao do mar", Match.norm("Canção do Mar (Live) - 2011 Remaster"))
        val found = matchPlaylist(
            SyncPlaylist("x:1", "x", "music", items = listOf(SyncTrack("Halo - Radio Edit", "Beyoncé"), SyncTrack("Other", "Nobody"))),
            listOf(SyncTrack("Halo", "Beyonce")),
        )
        assertEquals(listOf("fuzzy", "none"), found.items.map { it.match })
        assertEquals(3_723_000L, isoMs("PT1H2M3S"))
    }

    @Test
    fun pinsAreGroupedByTheirBoard() {
        val items = """[{"title":"a","boardName":"Art","images":{"orig":{"url":"u"}}},{"title":"b","boardName":"Art"}]"""
        val board = pinterest(Json.parseToJsonElement(items).jsonArray).single()
        assertEquals(2, board.count)
        assertEquals("u", board.image)
    }

    @Test
    fun theSyncedPlaylistsJoinTheMusicLibraryAndTheWebAppsStoreIsRead() {
        val stored = """{"updated":5,"playlists":[{"id":"spotify:1","source":"spotify","area":"music","kind":"playlist","title":"Synced",""" +
            """"owner":"","count":1,"url":"","image":"","items":[{"title":"T","artist":"Synced Artist","album":"Al","isrc":"",""" +
            """"durationMs":0,"url":"","image":"","match":"none"}],"matched":0}],"report":[{"id":"spotify","ok":true,"count":1}]}"""
        val synced = PageJson.decodeFromString(SyncLibrary.serializer(), stored)
        val lib = library(PageJson.decodeFromString(MusicData.serializer(), dataText("music")), synced)
        assertTrue("spotify:1" in lib.playlists && "Synced Artist" in lib.artists)
    }

    @Test
    fun aScheduleIsDueAfterItsInterval() {
        assertTrue(dueForSync("daily", 0, 1))
        assertTrue(!dueForSync("daily", 1000, 2000))
        assertTrue(dueForSync("weekly", 1, 8L * 86_400_000))
        assertTrue(!dueForSync("off", 0, 1))
    }
}
