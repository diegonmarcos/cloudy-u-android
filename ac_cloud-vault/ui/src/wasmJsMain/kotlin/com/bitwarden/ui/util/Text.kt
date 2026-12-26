package com.bitwarden.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Web twin of the Android [Text] (which is Parcelable and reads android Resources): the part shared screens use. */
interface Text {
    @Composable
    operator fun invoke(): String
}

private data class ResText(private val id: Int) : Text {
    @Composable
    override fun invoke(): String = stringResource(id)
}

private data class StringText(private val string: String) : Text {
    @Composable
    override fun invoke(): String = string
}

fun String.asText(): Text = StringText(this)

fun Int.asText(): Text = ResText(this)
