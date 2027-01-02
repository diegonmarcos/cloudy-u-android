package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap

/** #2490 what a shared tab needs from where it runs. [call] is the engine wire the page's bridge speaks (method name, string arguments,
 *  JSON answer, `{"error": why}` on failure), so the phone and the browser answer the same shapes. */
interface NewsHost {
    suspend fun call(method: String, vararg args: String): String
    fun openExternal(url: String)

    /** The platform's share sheet and clipboard, for an article's link. */
    fun share(title: String, url: String) {}
    fun copy(text: String) {}

    /** Whether the answers of [call] are the demo's ([DemoHost]); what a tab keeps across visits is stale when this flips. */
    suspend fun demo(): Boolean = false

    /** Epoch millis. */
    fun now(): Long
    /** A picture, sampled no smaller than [minSide] pixels on its short side. */
    suspend fun image(url: String, minSide: Int = 200): ImageBitmap?

    /** The saved set changed here: whatever else shows bookmarks re-reads it. */
    fun savedChanged()
}

/** Where the player sits, in dp from the top left of the tab. */
data class MediaSlot(val left: Int, val top: Int, val width: Int, val height: Int)

/** What the Media tab needs on top: the declaration, the policed fetch door, the optional key and the in-app player. */
interface MediaHost : NewsHost {
    /** data/media.json, verbatim. */
    fun config(): String

    /** A body from an allowed YouTube address; [force] is a refresh the reader asked for. Throws with the reason. */
    suspend fun fetch(url: String, force: Boolean): String
    fun remembered(key: String): String?
    fun remember(key: String, value: String)
    fun hasKey(): Boolean
    fun resumeSec(id: String): Int

    /** Plays the embed [url] in [slot]; false when there is no player, so the video opens outside. */
    fun play(url: String, slot: MediaSlot): Boolean
    fun playerMode(mini: Boolean, slot: MediaSlot)
}

/** The page's stored choices, under its own keys. */
interface PageKeys {
    suspend fun stored(key: String): String?
    suspend fun store(key: String, value: String)
}

/** What the News tab needs on top: the choices it keeps. */
interface FeedHost : NewsHost, PageKeys

/** What the Events tab needs on top: the declarations, the policed ticketer door, the Apify backend and the page's stored choices. */
interface EventsHost : NewsHost, PageKeys {
    /** data/event-finder.json, verbatim. */
    fun eventConfig(): String

    /** data/source-decl.json, verbatim. */
    fun sourceDecl(): String

    /** `{ok, status, body, age_ms, error}` of one declared request; the key is resolved behind the door. */
    suspend fun eventFetch(ticketer: String, request: String, force: Boolean): String

    /** `{ok, items, age_ms, code, error}` of one actor run. */
    suspend fun apifyRun(source: String, actor: String, input: String, cacheHours: Double, force: Boolean): String
    fun hasEventKey(id: String): Boolean
}

/** Everything the tabs need, one object per platform; [DemoHost] wraps it. */
interface AppHost : MediaHost, EventsHost, FeedHost, ConfigsHost
