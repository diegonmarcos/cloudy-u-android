package com.bitwarden.ui.platform.components.icon.model

import com.bitwarden.ui.util.Text

/** Web twin of the Android [IconData] (Parcelable there). */
sealed class IconData {
    abstract val contentDescription: Text?

    abstract val testTag: String?

    data class Local(
        val iconRes: Int,
        override val contentDescription: Text? = null,
        override val testTag: String? = null,
    ) : IconData()

    data class Network(
        val uri: String,
        val fallbackIconRes: Int,
        override val contentDescription: Text? = null,
        override val testTag: String? = null,
    ) : IconData()
}
