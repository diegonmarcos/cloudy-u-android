package com.bitwarden.ui.platform.components.icon

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.bitwarden.ui.platform.base.util.nullableTestTag
import com.bitwarden.ui.platform.components.icon.model.IconData
import com.bitwarden.ui.platform.components.util.rememberVectorPainter

/** Web twin of the Android BitwardenIcon: the page loads no remote icons (no Glide), a network icon draws its fallback. */
@Composable
fun BitwardenIcon(
    iconData: IconData,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    Icon(
        painter = rememberVectorPainter(
            id = when (iconData) {
                is IconData.Local -> iconData.iconRes
                is IconData.Network -> iconData.fallbackIconRes
            },
        ),
        contentDescription = iconData.contentDescription?.invoke(),
        tint = tint,
        modifier = modifier.nullableTestTag(tag = iconData.testTag),
    )
}
