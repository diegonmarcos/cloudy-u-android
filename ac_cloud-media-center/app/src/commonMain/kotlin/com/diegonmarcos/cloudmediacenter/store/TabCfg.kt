package com.diegonmarcos.cloudmediacenter.store

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

val CARD_SIZES = listOf("small" to "Small", "normal" to "Normal", "large" to "Large")

/** One tab's own settings, stored as web/cmc_cfg_<tab> in the web app's shape; a tab reads only the fields it has. */
@Serializable
data class TabCfg(
    val search: String = "",
    val start: String = "",
    val size: String = "normal",
    val durations: Boolean = true,
    @SerialName("profile_url") val profileUrl: String = "",
    val covers: Boolean = true,
    val expand: Boolean = false,
) {
    /** A URL that is not http(s) and a size that is not offered fall back to the defaults. */
    fun normal(): TabCfg {
        fun url(u: String) = u.trim().takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }.orEmpty()
        return copy(
            search = url(search),
            start = start.trim(),
            size = size.takeIf { s -> CARD_SIZES.any { it.first == s } } ?: "normal",
            profileUrl = url(profileUrl),
        )
    }
}

/** The Configs tabs that hold these fields: tab id of the page -> the web app's id and title. */
val CONFIG_TABS = listOf(
    "music" to "Music", "videos" to "Video", "gallery" to "Images / Boards", "books" to "Books", "feed" to "Feed",
)
