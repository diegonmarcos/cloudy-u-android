package com.diegonmarcos.cloudmediacenter.pages

/** What a page draws, as data: the screens render these, the parity tests read them. */
sealed class Block {
    data class Heading(val text: String) : Block()
    data class Cards(val cards: List<Card>, val shape: Shape, val shelf: Boolean = false) : Block()
    data class Tracks(val rows: List<Track>) : Block()
    data class Article(val post: PostView) : Block()
    data class Back(val label: String) : Block()
    data class Link(val label: String, val url: String) : Block()
    data class Empty(val text: String) : Block()
}

enum class Shape(val ratio: Float) { SQUARE(1f), VIDEO(16f / 9f), POSTER(2f / 3f) }

/** [url] opens outside; [playlist] and [movie] open inside the app. [color] fills a card with no [image]. */
data class Card(
    val title: String,
    val meta: String = "",
    val badge: String = "",
    val image: String? = null,
    val color: String = "",
    val url: String = "",
    val playlist: String = "",
    val movie: String = "",
)

data class Track(val number: Int?, val title: String, val sub: String, val url: String)

data class PostView(
    val id: String,
    val kind: String,
    val title: String,
    val text: String,
    val meta: String,
    val tags: List<String>,
    val body: String,
    val url: String,
)

data class SectionChip(val id: String, val label: String)

/** The search box, the chosen chip and the open music playlist. */
data class Query(val q: String = "", val section: String = "", val playlist: String = "")

fun matches(q: String, vararg parts: String): Boolean {
    val hay = parts.joinToString(" ").lowercase()
    return q.lowercase().split(Regex("\\s+")).all { hay.contains(it) }
}

fun plural(n: Int, word: String): String = "$n $word" + if (n == 1) "" else "s"

/** JavaScript's encodeURIComponent: every link out is built exactly as the web page built it. */
fun encodeComponent(text: String): String {
    val safe = "-_.!~*'()"
    return text.encodeToByteArray().joinToString("") { b ->
        val c = (b.toInt() and 0xff).toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in safe) {
            c.toString()
        } else {
            "%" + c.code.toString(16).uppercase().padStart(2, '0')
        }
    }
}

fun youtubeUrl(id: String): String = "https://www.youtube.com/watch?v=$id"

private fun youtubeThumb(id: String) = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

private fun hue(text: String): String = "hsl:" + text.fold(0) { h, c -> (h * 31 + c.code) % 360 }

private fun rated(rating: String) = if (rating.isNotEmpty() && rating != "N/A") "★ $rating" else ""

/* music: the Cards view */

fun tidalUrl(data: MusicData, title: String, artist: String): String = data.search + encodeComponent("$artist $title".trim())

fun trackRows(data: MusicData, rows: List<List<String>>, album: Boolean = false): List<Track> = rows.mapIndexed { i, t ->
    val title = t.getOrElse(0) { "" }
    val artist = t.getOrElse(1) { "" }
    val more = t.getOrElse(2) { "" }
    val sub = if (album && more.isNotEmpty()) "$artist · $more" else artist
    Track(i + 1, title, sub, tidalUrl(data, title, artist))
}

private data class Placed(val section: String, val folder: String, val playlist: Playlist)

private fun playlists(data: MusicData, section: String): List<Placed> = data.sections
    .filter { section.isEmpty() || it.name == section }
    .flatMap { s -> s.folders.flatMap { f -> f.playlists.map { Placed(s.name, f.name, it) } } }

private const val MAX_FOUND = 200

fun musicBlocks(data: MusicData, st: Query): List<Block> {
    if (st.playlist.isNotEmpty()) {
        val hit = playlists(data, "").firstOrNull { "${it.folder}/${it.playlist.name}" == st.playlist }
            ?: return listOf(Block.Empty("Playlist not found."))
        val rows = hit.playlist.items.filter { matches(st.q, it.getOrElse(0) { "" }, it.getOrElse(1) { "" }) }
        return listOf(
            Block.Back("‹ ${hit.folder}"),
            Block.Heading("${hit.playlist.name} · ${plural(hit.playlist.items.size, "track")}"),
            Block.Tracks(trackRows(data, rows)),
        )
    }
    if (st.q.isNotEmpty()) {
        val found = playlists(data, st.section).asSequence()
            .flatMap { p -> p.playlist.items.asSequence().map { it to p.playlist.name } }
            .filter { (t, _) -> matches(st.q, t.getOrElse(0) { "" }, t.getOrElse(1) { "" }) }
            .take(MAX_FOUND).toList()
        if (found.isEmpty()) return listOf(Block.Empty("No track matches “${st.q}”."))
        val rows = found.map { (t, list) ->
            val title = t.getOrElse(0) { "" }
            val artist = t.getOrElse(1) { "" }
            Track(null, title, "$artist · $list", tidalUrl(data, title, artist))
        }
        return listOf(Block.Heading(if (found.size >= MAX_FOUND) "First 200 tracks" else plural(found.size, "track")), Block.Tracks(rows))
    }
    return data.sections.filter { st.section.isEmpty() || it.name == st.section }.flatMap { s ->
        s.folders.flatMap { f ->
            listOf(
                Block.Heading("${s.name} · ${f.name}"),
                Block.Cards(
                    f.playlists.map { p ->
                        Card(p.name, plural(p.tracks, "track"), image = p.cover, color = hue(f.name + p.name), playlist = "${f.name}/${p.name}")
                    },
                    Shape.SQUARE,
                ),
            )
        }
    }
}

/* videos, gallery, books */

private fun videoCard(v: Video, durations: Boolean = true) = Card(
    v.title,
    badge = if (durations) v.duration else "",
    image = youtubeThumb(v.id),
    url = youtubeUrl(v.id),
)

fun videoBlocks(data: VideosData, st: Query, durations: Boolean = true): List<Block> = data.playlists
    .filter { st.section.isEmpty() || it.name == st.section }
    .flatMap { list ->
        val videos = list.videos.filter { matches(st.q, it.title, list.name) }
        if (videos.isEmpty()) {
            emptyList()
        } else {
            listOf(Block.Heading("${list.name} · ${plural(videos.size, "video")}"), Block.Cards(videos.map { videoCard(it, durations) }, Shape.VIDEO))
        }
    }.ifEmpty { listOf(Block.Empty("No video matches.")) }

fun galleryBlocks(data: GalleryData, st: Query): List<Block> {
    val boards = data.boards.filter { matches(st.q, it.name) }
    if (boards.isEmpty()) return listOf(Block.Empty("No board matches."))
    return listOf(
        Block.Cards(boards.map { Card(it.name, plural(it.pins, "pin"), image = it.cover, color = hue(it.name), url = it.url) }, Shape.SQUARE),
        Block.Link("All boards on Pinterest ↗", data.profileUrl),
    )
}

fun bookUrl(book: Book): String = if (book.isbn.isNotEmpty()) {
    "https://openlibrary.org/isbn/${book.isbn}"
} else {
    "https://openlibrary.org/search?q=" + encodeComponent("${book.title} ${book.author}")
}

fun bookBlocks(data: BooksData, st: Query, covers: Boolean = true): List<Block> {
    val books = data.books.filter { matches(st.q, it.title, it.author) }
    if (books.isEmpty()) return listOf(Block.Empty("No book matches."))
    val cards = books.map {
        val cover = if (!covers || it.isbn.isEmpty()) null else "https://covers.openlibrary.org/b/isbn/${it.isbn}-M.jpg?default=false"
        Card(it.title, it.author, image = cover, color = it.spine, url = bookUrl(it))
    }
    return listOf(Block.Cards(cards, Shape.POSTER))
}

/* feed */

private val KINDS = mapOf("markdown" to "Article", "article" to "Link", "tweet" to "Post", "rss" to "RSS")

private fun kind(type: String) = KINDS[type] ?: type

fun feedBlocks(data: FeedData, st: Query): List<Block> {
    val items = data.items.filter {
        (st.section.isEmpty() || KINDS[it.type] == st.section) && matches(st.q, it.title, it.text, it.source, it.tags.joinToString(" "))
    }
    if (items.isEmpty()) return listOf(Block.Empty("Nothing in the feed matches."))
    return items.map { p ->
        val meta = listOf(p.source.ifEmpty { p.author }, p.date.take(10), p.readMin?.let { "$it min read" }.orEmpty())
        Block.Article(PostView(p.id, kind(p.type), p.title, p.text, meta.filter { it.isNotEmpty() }.joinToString(" · "), p.tags, p.body, p.url))
    }
}

/* movies and documentaries */

fun movieCard(m: Movie) = Card(m.title, m.year, rated(m.rating), m.poster, hue(m.title), movie = m.id)

fun movieBlocks(data: MoviesData, st: Query): List<Block> {
    if (st.q.isNotEmpty()) {
        val hits = data.movies.values.filter { matches(st.q, it.title, it.year, it.genre, it.director) }
        if (hits.isEmpty()) return listOf(Block.Empty("No title matches."))
        return listOf(Block.Heading(plural(hits.size, "title")), Block.Cards(hits.map(::movieCard), Shape.POSTER))
    }
    return data.shelves.filter { st.section.isEmpty() || it.id == st.section }.flatMap { shelf ->
        val cards = shelf.ids.mapNotNull { data.movies[it] }.map(::movieCard)
        listOf(Block.Heading(shelf.name), Block.Cards(cards, Shape.POSTER, shelf = st.section.isEmpty()))
    }
}

fun docBlocks(data: DocsData, st: Query): List<Block> {
    val videos = data.videos.filter { matches(st.q, it.title) }
    val films = data.films.filter { matches(st.q, it.title, it.year, it.director) }
    val out = mutableListOf<Block>()
    if (videos.isNotEmpty() && st.section != "Films") {
        out += Block.Heading("On YouTube · ${plural(videos.size, "video")}")
        out += Block.Cards(videos.map { videoCard(it) }, Shape.VIDEO)
    }
    if (films.isNotEmpty() && st.section != "YouTube") {
        out += Block.Heading("Films and series · ${films.size}")
        out += Block.Cards(films.map(::movieCard), Shape.POSTER)
    }
    return out.ifEmpty { listOf(Block.Empty("No documentary matches.")) }
}

/** The detail sheet of a film or series. */
data class MovieDetail(
    val title: String,
    val poster: String?,
    val facts: String,
    val genre: String,
    val director: String,
    val plot: String,
    val imdbUrl: String,
    val trailerUrl: String,
)

fun movieDetail(imdb: String, m: Movie) = MovieDetail(
    m.title,
    m.poster,
    listOf(m.year, m.runtime, if (m.type == "series") "Series" else "", rated(m.rating)).filter { it.isNotEmpty() }.joinToString(" · "),
    m.genre,
    m.director.takeIf { it != "N/A" }.orEmpty(),
    m.plot,
    "$imdb${m.id}/",
    "https://www.youtube.com/results?search_query=" + encodeComponent("${m.title} ${m.year} trailer"),
)
