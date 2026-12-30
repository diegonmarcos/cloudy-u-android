package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap

/** #2490 what a shared tab needs from where it runs. [call] is the engine wire the page's bridge speaks (method name, string arguments,
 *  JSON answer, `{"error": why}` on failure), so the phone and the browser answer the same shapes. */
interface NewsHost {
    suspend fun call(method: String, vararg args: String): String
    fun openExternal(url: String)

    /** Epoch millis. */
    fun now(): Long
    suspend fun image(url: String): ImageBitmap?

    /** The saved set changed here: whatever else shows bookmarks re-reads it. */
    fun savedChanged()
}
