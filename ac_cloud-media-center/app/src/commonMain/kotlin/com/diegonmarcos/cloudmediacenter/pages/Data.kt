package com.diegonmarcos.cloudmediacenter.pages

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** The page data, web/data/<name>.json, field for field (data/regen.py writes it). */
val PageJson = Json { ignoreUnknownKeys = true }

@Serializable
data class MusicData(val search: String, val profile: Profile, val sections: List<MusicSection>)

@Serializable
data class Profile(val username: String, val playlists: Int, val tracks: Int)

@Serializable
data class MusicSection(val name: String, val folders: List<MusicFolder>)

@Serializable
data class MusicFolder(val name: String, val playlists: List<Playlist>)

/** [items] rows are title, artist, album. */
@Serializable
data class Playlist(val name: String, val tracks: Int, val cover: String? = null, val items: List<List<String>>)

@Serializable
data class VideosData(val playlists: List<VideoList>)

@Serializable
data class VideoList(val name: String, val videos: List<Video>)

@Serializable
data class Video(val id: String, val title: String, val duration: String = "")

@Serializable
data class GalleryData(@SerialName("profile_url") val profileUrl: String, val boards: List<Board>)

@Serializable
data class Board(val name: String, val pins: Int, val cover: String? = null, val url: String)

@Serializable
data class BooksData(val books: List<Book>, val vinyls: List<Vinyl> = emptyList())

/** In the data, drawn by no page (as on the web). */
@Serializable
data class Vinyl(val title: String, val artist: String, val year: Int = 0, val mbid: String = "", val color: String = "")

@Serializable
data class Book(val title: String, val author: String, val isbn: String = "", val spine: String = "")

@Serializable
data class FeedData(val items: List<Post>)

@Serializable
data class Post(
    val id: String,
    val type: String,
    val title: String = "",
    val text: String = "",
    val body: String = "",
    val url: String = "",
    val source: String = "",
    val author: String = "",
    val date: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("read_min") val readMin: Int? = null,
)

@Serializable
data class Movie(
    val id: String,
    val title: String,
    val year: String = "",
    val type: String = "movie",
    val rating: String = "",
    val genre: String = "",
    val plot: String = "",
    val director: String = "",
    val runtime: String = "",
    val poster: String? = null,
)

@Serializable
data class Shelf(val id: String, val name: String, val ids: List<String>)

@Serializable
data class MoviesData(val imdb: String, val movies: Map<String, Movie>, val shelves: List<Shelf>)

@Serializable
data class DocsData(val videos: List<Video>, val films: List<Movie>)

/** An artist's value is [genre, year, kind], or 0 when neither source knows it. */
@Serializable
data class ArtistMeta(val artists: Map<String, JsonElement>)

@Serializable
data class GenreStream(
    val axis: List<List<Double>>,
    val years: List<Int>,
    val bands: List<Band>,
    val tags: List<GenreWords> = emptyList(),
)

/** The words data/regen.py sorts an artist into a band by. */
@Serializable
data class GenreWords(val band: String, val words: List<String>)

@Serializable
data class Band(val id: String, val label: String, val color: String, val shares: List<Double>)
