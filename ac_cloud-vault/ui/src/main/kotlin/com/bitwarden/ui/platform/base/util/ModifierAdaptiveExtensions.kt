package com.bitwarden.ui.platform.base.util

import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.bitwarden.annotation.OmitFromCoverage
import com.bitwarden.ui.platform.model.WindowSize
import com.bitwarden.ui.platform.util.getWindowSize

/**
 * This is a [Modifier] extension for ensuring that the content uses the standard horizontal margin.
 */
@OmitFromCoverage
@Stable
@Composable
fun Modifier.standardHorizontalMargin(
    compact: Dp = 16.dp,
    medium: Dp = 48.dp,
): Modifier =
    standardHorizontalMargin(
        compact = compact,
        medium = medium,
        windowAdaptiveInfo = currentWindowAdaptiveInfo(),
    )

/**
 * This is a [Modifier] extension for ensuring that the content uses the standard horizontal margin.
 */
@OmitFromCoverage
@Stable
fun Modifier.standardHorizontalMargin(
    compact: Dp = 16.dp,
    medium: Dp = 48.dp,
    windowAdaptiveInfo: WindowAdaptiveInfo,
): Modifier =
    this then StandardHorizontalMarginElement(
        compact = compact,
        medium = medium,
        windowAdaptiveInfo = windowAdaptiveInfo,
    )

private data class StandardHorizontalMarginElement(
    private val compact: Dp,
    private val medium: Dp,
    private val windowAdaptiveInfo: WindowAdaptiveInfo,
) : ModifierNodeElement<StandardHorizontalMarginElement.StandardHorizontalMarginConsumerNode>() {
    override fun create(): StandardHorizontalMarginConsumerNode =
        StandardHorizontalMarginConsumerNode(
            compact = compact,
            medium = medium,
            windowAdaptiveInfo = windowAdaptiveInfo,
        )

    override fun update(node: StandardHorizontalMarginConsumerNode) {
        node.compact = compact
        node.medium = medium
    }

    class StandardHorizontalMarginConsumerNode(
        var compact: Dp,
        var medium: Dp,
        private val windowAdaptiveInfo: WindowAdaptiveInfo,
    ) : Modifier.Node(),
        LayoutModifierNode {
        override fun MeasureScope.measure(
            measurable: Measurable,
            constraints: Constraints,
        ): MeasureResult {
            val paddingPx = when (windowAdaptiveInfo.getWindowSize()) {
                WindowSize.Compact -> compact.roundToPx()
                WindowSize.Medium -> medium.roundToPx()
            }

            // Account for the padding on each side.
            val horizontalPx = paddingPx * 2
            // Measure the placeable within the horizontal space accounting for the padding Px.
            val placeable = measurable.measure(
                constraints = constraints.offset(
                    horizontal = -horizontalPx,
                    vertical = 0,
                ),
            )
            // The width of the placeable plus the total padding, used to create the layout.
            val width = constraints.constrainWidth(width = placeable.width + horizontalPx)
            return layout(width = width, height = placeable.height) {
                placeable.place(x = paddingPx, y = 0)
            }
        }
    }
}
