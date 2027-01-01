package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.cloudmediacenter.pages.ArtistMeta
import com.diegonmarcos.cloudmediacenter.pages.Box
import com.diegonmarcos.cloudmediacenter.pages.GenreStream
import com.diegonmarcos.cloudmediacenter.pages.MUSIC_VIEWS
import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.MusicStore
import com.diegonmarcos.cloudmediacenter.pages.PageJson
import com.diegonmarcos.cloudmediacenter.pages.TAG_H
import com.diegonmarcos.cloudmediacenter.pages.chartLayout
import com.diegonmarcos.cloudmediacenter.pages.edges
import com.diegonmarcos.cloudmediacenter.pages.folderRows
import com.diegonmarcos.cloudmediacenter.pages.library
import com.diegonmarcos.cloudmediacenter.pages.places
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2526 Music's Cards | Folders | Chart: the properties test/test-media-center-music.sh holds the web page to. */
class MusicViewsTest {
    private val music = PageJson.decodeFromString(MusicData.serializer(), dataText("music"))
    private val stream = PageJson.decodeFromString(GenreStream.serializer(), dataText("genre-stream"))
    private val meta = PageJson.decodeFromString(ArtistMeta.serializer(), dataText("artist-meta"))
    private val lib = library(music)

    private fun folder(store: MusicStore, name: String, parent: String, now: Long) = checkNotNull(store.createFolder(name, parent, now))

    @Test
    fun threeViewsCardsFirst() {
        assertEquals(listOf("Cards", "Folders", "Chart"), MUSIC_VIEWS.map { it.second })
        assertEquals("cards", MusicStore.parse(null).view)
    }

    @Test
    fun foldersNestAndNeverMoveIntoThemselves() {
        val (one, a) = folder(MusicStore(), "Road", "", 1000)
        val (two, b) = folder(one, "Night", a, 2000)
        assertNull(two.createFolder("  ", "", 3000))
        assertNull(two.moveFolder(a, b))
        assertNull(two.moveFolder(a, a))
        assertNotNull(two.moveFolder(b, ""))
        val gone = two.putItem("playlist", lib.playlists.keys.first(), a, 10).deleteFolder(a)
        assertEquals("", gone.folder(b)?.parent)
        assertEquals("", gone.items.single().folder)
    }

    @Test
    fun aFolderHoldsAPlaylistAnArtistAndAnAlbumAndPinsComeFirst() {
        val (one, a) = folder(MusicStore(), "Road", "", 1000)
        val (two, c) = folder(one, "Zed", "", 3000)
        val list = lib.playlists.keys.first()
        val filed = two.putItem("playlist", list, a, 10).putItem("artist", lib.artists.keys.first(), a, 11)
            .putItem("album", lib.albums.keys.first(), a, 12)
        assertEquals(3, folderRows(filed, lib, a, "").size)
        assertTrue(folderRows(filed, lib, "", "").none { it.type == "playlist" && it.ref == list })
        assertEquals(c, folderRows(filed.togglePin("folder", c, 0), lib, "", "").first().ref)
    }

    /** The web page wrote this exact shape to files/music-library.json: an update must lose none of it. */
    @Test
    fun theStoredFileOfTheWebAppIsReadWhole() {
        val stored = """{"version":1,"view":"chart","sort":"alpha",""" +
            """"folders":[{"id":"f1","name":"Road","parent":"","pinned":true,"added":5}],""" +
            """"items":[{"type":"artist","ref":"Nina Simone","folder":"f1","pinned":false,"added":7}]}"""
        val store = MusicStore.parse(stored)
        assertEquals("chart" to "alpha", store.view to store.sort)
        assertEquals("Road", store.folder("f1")?.name)
        assertTrue(store.folder("f1")?.pinned == true)
        assertEquals("f1", store.item("artist", "Nina Simone")?.folder)
        assertEquals(stored, store.text())
    }

    @Test
    fun aBrokenStoreStillOpens() {
        val cycle = """{"folders":[{"id":"a","name":"A","parent":"b"},{"id":"b","name":"B","parent":"a"},{"id":"c","name":"C","parent":"x"}],""" +
            """"items":[{"type":"artist","ref":"X","folder":"gone"},{"type":"nope","ref":"Y"}],"view":"nope"}"""
        val store = MusicStore.parse(cycle)
        assertTrue(store.folders.any { it.parent == "" })
        assertTrue(store.folders.none { store.folder(it.parent)?.parent == it.id })
        assertEquals("", store.folder("c")?.parent)
        assertEquals("", store.items.single().folder)
        assertEquals("cards", store.view)
        assertEquals(MusicStore(), MusicStore.parse("not json"))
    }

    @Test
    fun everyArtistIsPinnedOrListedWithAReason() {
        val all = places(lib, meta, stream)
        assertEquals(lib.artists.size, all.placed.size + all.cant.size)
        assertTrue(all.placed.isNotEmpty())
        assertTrue(all.cant.all { it.reason.isNotEmpty() })
    }

    @Test
    fun sharesFillTheWidthEveryYear() {
        stream.years.forEach { year -> assertEquals(1.0, stream.edges(year.toDouble()).last().second, 1e-9) }
    }

    @Test
    fun tagsNeverCoverEachOtherAndNobodyIsLost() {
        val placed = places(lib, meta, stream).placed
        listOf(360f to 1f, 1200f to 3f).forEach { (width, zoom) ->
            val layout = chartLayout(placed, stream, width, zoom)
            assertEquals(placed.size, layout.tags.size + layout.more.sumOf { it.artists.size })
            assertEquals(placed.size, layout.dots.size)
            val boxes = layout.tags.map { it.box }.sortedBy { it.y }
            val covered = boxes.indices.any { i ->
                var j = i + 1
                var hit = false
                while (!hit && j < boxes.size && boxes[j].y < boxes[i].y + TAG_H) {
                    hit = overlap(boxes[i], boxes[j])
                    j++
                }
                hit
            }
            assertTrue("no tag covers another", !covered)
        }
    }

    private fun overlap(a: Box, b: Box) = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
}
