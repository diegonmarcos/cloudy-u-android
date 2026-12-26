package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** A link page: one tappable row that opens another tab through the host's `page:<section>/<page>` seam. */
@Composable
fun LinkPageScreen(target: String, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    Text(
        "Open ${target.removePrefix("page:").replace('/', ' ')}  >",
        color = p.accent,
        modifier = Modifier.fillMaxWidth()
            .clickable(enabled = target.isNotBlank()) { onOpen(target) }
            .padding(16.dp),
    )
}
