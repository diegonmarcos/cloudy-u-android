package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2207 stage B: the card, moved unchanged out of C3Kit.kt (whose palette and fragment host are Android) so the shared pages that draw it compile on the wasm page. */
/** The bordered rounded card every C3 list row and block sits in; tappable when [onClick] is set. */
@Composable
internal fun C3Card(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitDensity.medium)
    Column(
        Modifier.fillMaxWidth().padding(bottom = KitDensity.small)
            .background(p.surface, shape).border(1.dp, p.hairline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(KitDensity.medium),
        content = content,
    )
}
