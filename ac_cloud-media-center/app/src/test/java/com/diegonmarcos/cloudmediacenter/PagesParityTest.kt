package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.cloudmediacenter.pages.ArtistMeta
import com.diegonmarcos.cloudmediacenter.pages.Block
import com.diegonmarcos.cloudmediacenter.pages.BooksData
import com.diegonmarcos.cloudmediacenter.pages.DATA_FILES
import com.diegonmarcos.cloudmediacenter.pages.DocsData
import com.diegonmarcos.cloudmediacenter.pages.FeedData
import com.diegonmarcos.cloudmediacenter.pages.GalleryData
import com.diegonmarcos.cloudmediacenter.pages.GenreStream
import com.diegonmarcos.cloudmediacenter.pages.MoviesData
import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.Query
import com.diegonmarcos.cloudmediacenter.pages.Section
import com.diegonmarcos.cloudmediacenter.pages.VideosData
import com.diegonmarcos.cloudmediacenter.pages.encodeComponent
import com.diegonmarcos.cloudmediacenter.pages.section
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** web/data/<name>.json, the same files the web pages draw. */
fun dataText(name: String): String = File("../web/data/$name.json").readText()

/**
 * #2526 field parity: every page of the web app, read straight from web/data and compared with what the Kotlin page draws.
 */
class PagesParityTest {
    private fun raw(name: String): JsonObject = Json.parseToJsonElement(dataText(name)).jsonObject

    private fun JsonElement?.text(): String = if (this == null || this is JsonNull) "" else jsonPrimitive.content

    private fun JsonObject.objects(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    private fun page(tab: String): Section = section(tab, dataText(DATA_FILES.getValue(tab)))

    private fun cards(tab: String, q: Query = Query()) = page(tab).blocks(q).filterIsInstance<Block.Cards>().flatMap { it.cards }

    private fun headings(tab: String) = page(tab).blocks(Query()).filterIsInstance<Block.Heading>().map { it.text }

    /** A model that drops a field of the data does not decode it. */
    @Test
    fun theModelsReadEveryFieldOfTheData() {
        val strict = Json { ignoreUnknownKeys = false }
        fun <T> read(name: String, s: KSerializer<T>) {
            val body = JsonObject(raw(name).filterKeys { it !in setOf("_doc", "source", "schemaVersion") })
            strict.decodeFromJsonElement(s, body)
        }
        read("music", MusicData.serializer())
        read("videos", VideosData.serializer())
        read("gallery", GalleryData.serializer())
        read("books", BooksData.serializer())
        read("feed", FeedData.serializer())
        read("movies", MoviesData.serializer())
        read("documentaries", DocsData.serializer())
        read("genre-stream", GenreStream.serializer())
        read("artist-meta", ArtistMeta.serializer())
    }

    @Test
    fun musicCardsKeepEverySectionFolderPlaylistCoverAndTrack() {
        val sections = raw("music").objects("sections")
        val folders = sections.flatMap { s -> s.objects("folders").map { s.getValue("name").text() to it } }
        assertEquals(folders.map { (s, f) -> "$s · ${f.getValue("name").text()}" }, headings("music"))
        val lists = folders.flatMap { (_, f) -> f.objects("playlists").map { f.getValue("name").text() to it } }
        val drawn = cards("music")
        assertEquals(lists.map { (f, p) -> "$f/${p.getValue("name").text()}" }, drawn.map { it.playlist })
        assertEquals(lists.map { it.second["cover"].text() }, drawn.map { it.image.orEmpty() })
        lists.zip(drawn).forEach { (list, card) ->
            val n = list.second.getValue("tracks").text().toInt()
            assertEquals("$n track" + if (n == 1) "" else "s", card.meta)
        }
    }

    @Test
    fun aPlaylistListsEveryTrackWithItsTidalSearch() {
        val music = raw("music")
        val folder = music.objects("sections").first().objects("folders").first()
        val list = folder.objects("playlists").first()
        val ref = "${folder.getValue("name").text()}/${list.getValue("name").text()}"
        val rows = page("music").blocks(Query(playlist = ref)).filterIsInstance<Block.Tracks>().single().rows
        val items = list.getValue("items").jsonArray.map { row -> row.jsonArray.map { it.text() } }
        assertEquals(items.map { it[0] }, rows.map { it.title })
        assertEquals(items.map { it[1] }, rows.map { it.sub })
        assertEquals(items.map { music.getValue("search").text() + encodeComponent("${it[1]} ${it[0]}".trim()) }, rows.map { it.url })
    }

    @Test
    fun linksAreEncodedAsTheWebPageEncodedThem() {
        assertEquals("AC%2FDC%20%26%20Bj%C3%B6rk!'()*-_.~%3F%23", encodeComponent("AC/DC & Björk!'()*-_.~?#"))
    }

    @Test
    fun videosKeepEveryPlaylistAndVideo() {
        val lists = raw("videos").objects("playlists").filter { it.objects("videos").isNotEmpty() }
        val videos = lists.flatMap { it.objects("videos") }
        val drawn = cards("videos")
        assertEquals(videos.map { it.getValue("title").text() }, drawn.map { it.title })
        assertEquals(videos.map { it["duration"].text() }, drawn.map { it.badge })
        assertEquals(videos.map { "https://www.youtube.com/watch?v=" + it.getValue("id").text() }, drawn.map { it.url })
        assertTrue(headings("videos").zip(lists).all { (h, l) -> h.startsWith(l.getValue("name").text() + " · ") })
    }

    @Test
    fun galleryKeepsEveryBoardAndTheProfileLink() {
        val boards = raw("gallery").objects("boards")
        val drawn = cards("gallery")
        assertEquals(boards.map { it.getValue("name").text() }, drawn.map { it.title })
        assertEquals(boards.map { it["cover"].text() }, drawn.map { it.image.orEmpty() })
        assertEquals(boards.map { it.getValue("url").text() }, drawn.map { it.url })
        assertTrue(drawn.zip(boards).all { (c, b) -> c.meta.startsWith(b.getValue("pins").text() + " pin") })
        val link = page("gallery").blocks(Query()).filterIsInstance<Block.Link>().single()
        assertEquals(raw("gallery").getValue("profile_url").text(), link.url)
    }

    @Test
    fun booksKeepEveryBookCoverSpineAndLink() {
        val books = raw("books").objects("books")
        val drawn = cards("books")
        assertEquals(books.map { it.getValue("title").text() }, drawn.map { it.title })
        assertEquals(books.map { it.getValue("author").text() }, drawn.map { it.meta })
        assertEquals(books.map { it.getValue("spine").text() }, drawn.map { it.color })
        books.zip(drawn).forEach { (b, c) ->
            val isbn = b.getValue("isbn").text()
            if (isbn.isNotEmpty()) {
                assertEquals("https://covers.openlibrary.org/b/isbn/$isbn-M.jpg?default=false", c.image)
                assertEquals("https://openlibrary.org/isbn/$isbn", c.url)
            }
        }
    }

    @Test
    fun feedKeepsEveryPostWithItsBodyTagsAndLink() {
        val items = raw("feed").objects("items")
        val posts = page("feed").blocks(Query()).filterIsInstance<Block.Article>().map { it.post }
        assertEquals(items.map { it.getValue("id").text() }, posts.map { it.id })
        items.zip(posts).forEach { (raw, post) ->
            assertEquals(raw["title"].text(), post.title)
            assertEquals(raw["text"].text(), post.text)
            assertEquals(raw["body"].text(), post.body)
            assertEquals(raw["url"].text(), post.url)
            assertEquals(raw["tags"]?.jsonArray?.map { it.text() }.orEmpty(), post.tags)
            assertTrue(post.meta.contains(raw["date"].text().take(10)))
        }
    }

    @Test
    fun moviesKeepEveryShelfPosterAndDetailField() {
        val data = raw("movies")
        val movies = data.getValue("movies").jsonObject
        val shelves = data.objects("shelves")
        assertEquals(shelves.map { it.getValue("name").text() }, headings("movies"))
        val ids = shelves.flatMap { s -> s.getValue("ids").jsonArray.map { it.text() } }.filter { it in movies }
        assertEquals(ids, cards("movies").map { it.movie })
        val section = page("movies")
        movies.forEach { (id, v) ->
            val m = v.jsonObject
            val d = checkNotNull(section.movie(id))
            assertEquals(m["title"].text(), d.title)
            assertEquals(m["poster"].text(), d.poster.orEmpty())
            assertEquals(m["genre"].text(), d.genre)
            assertEquals(m["plot"].text(), d.plot)
            assertEquals(m["director"].text().takeIf { it != "N/A" }.orEmpty(), d.director)
            listOf("year", "runtime").forEach { assertTrue(d.facts.contains(m[it].text())) }
            val rating = m["rating"].text()
            if (rating.isNotEmpty() && rating != "N/A") assertTrue(d.facts.contains("★ $rating"))
            assertEquals(data.getValue("imdb").text() + id + "/", d.imdbUrl)
        }
    }

    @Test
    fun documentariesKeepTheVideosAndTheFilms() {
        val data = raw("documentaries")
        val drawn = cards("docs")
        val videos = data.objects("videos").map { it.getValue("title").text() }
        val films = data.objects("films").map { it.getValue("title").text() }
        assertEquals(videos + films, drawn.map { it.title })
        assertEquals(films, cards("docs", Query(section = "Films")).map { it.title })
        assertEquals(videos, cards("docs", Query(section = "YouTube")).map { it.title })
        data.objects("films").forEach { assertTrue(page("docs").movie(it.getValue("id").text()) != null) }
    }

    @Test
    fun headersAndChipsAreTheWebPagesOwn() {
        val music = raw("music")
        assertEquals("${music.getValue("profile").jsonObject.getValue("tracks").text()} tracks on TIDAL", page("music").sub)
        assertEquals(music.objects("sections").map { it.getValue("name").text() }, page("music").chips.map { it.label })
        assertEquals("${raw("videos").objects("playlists").size} playlists on YouTube", page("videos").sub)
        assertEquals("${raw("gallery").objects("boards").size} boards on Pinterest", page("gallery").sub)
        assertEquals("${raw("books").objects("books").size} books on the shelf", page("books").sub)
        assertEquals("${raw("feed").objects("items").size} items", page("feed").sub)
        assertEquals("${raw("movies").getValue("movies").jsonObject.size} titles", page("movies").sub)
        assertEquals(raw("movies").objects("shelves").map { it.getValue("name").text() }, page("movies").chips.map { it.label })
        assertEquals(listOf("YouTube", "Films"), page("docs").chips.map { it.label })
    }

    @Test
    fun searchFindsByTheSameWords() {
        val movie = raw("movies").getValue("movies").jsonObject.values.first().jsonObject
        val found = cards("movies", Query(q = movie.getValue("title").text().lowercase()))
        assertTrue(found.any { it.title == movie.getValue("title").text() })
        assertTrue(page("books").blocks(Query(q = "zzzz-no-such")).single() is Block.Empty)
        val tracks = page("music").blocks(Query(q = "a")).filterIsInstance<Block.Tracks>().single().rows
        assertEquals(200, tracks.size)
    }
}
