package com.diegonmarcos.cloudmediacenter.pages

import com.diegonmarcos.cloudmediacenter.store.TabCfg

/** One tab's favourites page: its data, its header, its chips and what it draws. */
class Section(
    val sub: String,
    val hint: String,
    val chips: List<SectionChip>,
    val blocks: (Query) -> List<Block>,
    val movie: (String) -> MovieDetail? = { null },
)

/** tab id -> the data file under web/data that its favourites page reads. */
val DATA_FILES = mapOf(
    "books" to "books", "gallery" to "gallery", "music" to "music", "feed" to "feed",
    "videos" to "videos", "docs" to "documentaries", "movies" to "movies",
)

private const val IMDB = "https://www.imdb.com/title/"

private fun chips(names: List<String>) = names.map { SectionChip(it, it) }

fun section(tab: String, text: String, cfg: TabCfg = TabCfg()): Section = when (tab) {
    "music" -> PageJson.decodeFromString(MusicData.serializer(), text).let { d ->
        Section(
            "${plural(d.profile.tracks, "track")} on TIDAL", "Search tracks or artists",
            chips(d.sections.map { it.name }), { musicBlocks(if (cfg.search.isEmpty()) d else d.copy(search = cfg.search), it) },
        )
    }
    "videos" -> PageJson.decodeFromString(VideosData.serializer(), text).let { d ->
        Section(
            "${plural(d.playlists.size, "playlist")} on YouTube", "Search videos",
            chips(d.playlists.map { it.name }), { videoBlocks(d, it, cfg.durations) },
        )
    }
    "gallery" -> PageJson.decodeFromString(GalleryData.serializer(), text).let { d ->
        Section("${plural(d.boards.size, "board")} on Pinterest", "Search boards", emptyList(), { galleryBlocks(if (cfg.profileUrl.isEmpty()) d else d.copy(profileUrl = cfg.profileUrl), it) })
    }
    "books" -> PageJson.decodeFromString(BooksData.serializer(), text).let { d ->
        Section("${plural(d.books.size, "book")} on the shelf", "Search title or author", emptyList(), { bookBlocks(d, it, cfg.covers) })
    }
    "feed" -> PageJson.decodeFromString(FeedData.serializer(), text).let { d ->
        val kinds = d.items.map { mapOf("markdown" to "Article", "article" to "Link", "tweet" to "Post", "rss" to "RSS")[it.type] ?: it.type }
        Section(plural(d.items.size, "item"), "Search the feed", chips(kinds.distinct()), { feedBlocks(d, it) })
    }
    "movies" -> PageJson.decodeFromString(MoviesData.serializer(), text).let { d ->
        Section(
            plural(d.movies.size, "title"), "Search title, genre, director", d.shelves.map { SectionChip(it.id, it.name) },
            { movieBlocks(d, it) }, { id -> d.movies[id]?.let { movieDetail(d.imdb, it) } },
        )
    }
    else -> PageJson.decodeFromString(DocsData.serializer(), text).let { d ->
        val n = d.videos.size + d.films.size
        Section(
            if (n == 1) "1 documentary" else "$n documentaries", "Search documentaries", chips(listOf("YouTube", "Films")),
            { docBlocks(d, it) }, { id -> d.films.firstOrNull { it.id == id }?.let { movieDetail(IMDB, it) } },
        )
    }
}
