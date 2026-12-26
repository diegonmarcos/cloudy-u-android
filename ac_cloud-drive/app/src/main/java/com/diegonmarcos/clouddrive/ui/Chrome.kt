package com.diegonmarcos.clouddrive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.superapp.bottomnav.bottomNavPillShape

/**
 * The top pill: raised surface, true semicircle ends (the island pill of libs:bottomnav),
 * title + optional monospace subtitle, optional leading control and trailing actions.
 */
@Composable
fun ToolbarIsland(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(topIslandInsets())
            .padding(horizontal = DriveMetrics.gutter, vertical = DriveMetrics.gapWide),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = DriveMetrics.islandHeight)
                .testTag(DriveTags.ISLAND)
                .clip(bottomNavPillShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = DriveMetrics.pad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) leading()
            Column(Modifier.weight(1f).padding(horizontal = DriveMetrics.pad)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            actions()
        }
    }
}

/** An icon action inside an island, a card or a bar. */
@Composable
fun IslandAction(icon: ImageVector, description: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(DriveMetrics.tap)) { Icon(icon, contentDescription = description, tint = if (enabled) tint else tint.copy(alpha = 0.4f), modifier = Modifier.size(DriveMetrics.icon)) }
}

/**
 * THE card. Header (bold), optional badge (declared / private / --delete), optional
 * StatusLight at the header's end, optional one-line summary, then the body.
 */
@Composable
fun DriveCard(
    header: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    light: StatusLight.State? = null,
    summary: String? = null,
    summaryMonospace: Boolean = false,
    hero: Boolean = false,
    onClick: (() -> Unit)? = null,
    tag: String = DriveTags.CARD,
    body: @Composable ColumnScope.() -> Unit = {},
) {
    val shape = RoundedCornerShape(DriveMetrics.cardRadius)
    var m = modifier
        .fillMaxWidth()
        .padding(horizontal = DriveMetrics.gutter, vertical = DriveMetrics.gapWide)
        .testTag(tag)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surface)
    if (hero) m = m.border(DriveMetrics.hairline, MaterialTheme.colorScheme.primary, shape) else m = m.border(DriveMetrics.hairline, MaterialTheme.colorScheme.outline, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(DriveMetrics.cardPadding)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(header, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (badge != null) CapsuleBadge(badge)
            if (light != null) { Spacer(Modifier.width(DriveMetrics.pad)); StatusLightRow(light, header) }
        }
        if (!summary.isNullOrBlank()) {
            Text(
                summary, Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.bodySmall,
                fontFamily = if (summaryMonospace) FontFamily.Monospace else FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        body()
    }
}

/** A card with a linear indicator (determinate when a fraction is known) and a monospace detail line. */
@Composable
fun ProgressCard(title: String, detail: String, fraction: Float? = null, onCancel: (() -> Unit)? = null, cancelLabel: String = stringResource(R.string.chrome_cancel)) {
    val shape = RoundedCornerShape(DriveMetrics.cardRadius)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.gutter, vertical = DriveMetrics.gapWide).testTag(DriveTags.PROGRESS)
            .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant).padding(DriveMetrics.cardPadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onCancel != null) Pill(cancelLabel, onCancel)
        }
        if (fraction != null) LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = DriveMetrics.gapWide))
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = DriveMetrics.gapWide))
        Text(detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * #603 THE storage bar of the chrome, one declaration: the used fraction as a pill-shaped
 * indicator over "<free> free of <total>". Was private to the Files pane until Home needed
 * the same bar for the same two stores; two bars drawn from one number is how they drift.
 *
 * @param usage available bytes to total bytes, as StatFs reports them.
 */
@Composable
fun StorageBar(usage: Pair<Long, Long>, label: String, modifier: Modifier = Modifier, tag: String = DriveTags.FILES_STORAGE_BAR) {
    val (free, total) = usage
    val used = if (total > 0) ((total - free).toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
    Column(modifier.fillMaxWidth().testTag(tag).padding(horizontal = DriveMetrics.padWide, vertical = DriveMetrics.gap)) {
        LinearProgressIndicator(progress = { used }, modifier = Modifier.fillMaxWidth().height(DriveMetrics.gapWide).clip(bottomNavPillShape))
        Text(label, Modifier.padding(top = DriveMetrics.tight), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(DriveMetrics.padWide).testTag(DriveTags.ERROR), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = colorResource(R.color.status_light_off), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (onRetry != null) { Spacer(Modifier.height(DriveMetrics.padWide)); Pill(stringResource(R.string.chrome_retry), onRetry) }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(DriveMetrics.padWide).testTag(DriveTags.LOADING), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/**
 * #1356 a sideways-scrolling row says it scrolls: while more content lies past its end edge, the last [DriveMetrics.fadeEdge]
 * fade out (a column or chip at the edge reads as "behind the fade", never as cut off).
 */
fun Modifier.scrollFadeEnd(show: Boolean): Modifier = if (!show) this else this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = DriveMetrics.fadeEdge.toPx().coerceAtMost(size.width)
        drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.graphics.Color.Transparent), startX = size.width - w, endX = size.width),
            topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f), size = androidx.compose.ui.geometry.Size(w, size.height),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }
