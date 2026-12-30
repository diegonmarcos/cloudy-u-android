package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap

/** #2490 what a shared tab needs from where it runs. [call] is the engine wire the page's bridge speaks (method name, string arguments,
 *  JSON answer, `{"error": why}` on failure), so the phone and the browser answer the same shapes. */
interface NewsHost {
    suspend fun call(method: String, vararg args: String): String
    fun openExternal(url: String)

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
