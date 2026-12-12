package org.fossify.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption

/**
 * #2102 THE round icon button of every Cloud Dialer screen (Keypad call row, WhatsApp actions, SIM QR actions, perms asks): a circle in the
 * theme's tab-strip colour (the accent for the one primary action) with a real icon and a label below. Theme tokens only, one size.
 */
object DialerRoundButtonSpec {
    val SIZE: Dp = 48.dp
    val PRIMARY_SIZE: Dp = 60.dp
    val SLOT_WIDTH: Dp = 68.dp
}

@Composable
fun DialerRoundButton(
    icon: ImageVector, label: String, c: ThemeColors, onClick: () -> Unit,
    modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, tag: String = "",
) {
    val size = if (primary) DialerRoundButtonSpec.PRIMARY_SIZE else DialerRoundButtonSpec.SIZE
    Column(
        modifier.width(DialerRoundButtonSpec.SLOT_WIDTH).alpha(if (enabled) 1f else 0.4f),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).background(if (primary) c.accent else c.tabStrip)
                .let { if (tag.isNotEmpty()) it.testTag(tag) else it }
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = if (primary) c.top else c.ink) }
        KitStoreCaption(label, color = c.inkDim, modifier = Modifier.width(DialerRoundButtonSpec.SLOT_WIDTH), align = TextAlign.Center)
    }
}
