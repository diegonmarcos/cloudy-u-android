package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.shim.ShimResources

/*
 * #2216 S3 the Android resource functions of androidx.compose.ui.res for the browser, over the generated resource table of the app's real res/ files
 * (com.diegonmarcos.fleet.shim.ShimResources). Same names, same signatures, so a screen file compiles unchanged on both targets.
 */

@Composable
@ReadOnlyComposable
fun stringResource(id: Int): String = ShimResources.string(id)

@Composable
@ReadOnlyComposable
fun stringResource(id: Int, vararg formatArgs: Any): String = ShimResources.format(ShimResources.string(id), formatArgs)

@Composable
@ReadOnlyComposable
fun stringArrayResource(id: Int): Array<String> = ShimResources.stringArray(id).toTypedArray()

@Composable
@ReadOnlyComposable
fun pluralStringResource(id: Int, count: Int): String = ShimResources.plural(id, count)

@Composable
@ReadOnlyComposable
fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String = ShimResources.format(ShimResources.plural(id, count), formatArgs)

@Composable
@ReadOnlyComposable
fun colorResource(id: Int): Color = Color(ShimResources.color(id))

/** Android's dimensionResource returns dp: an sp or px value is converted the way Android's Resources.getDimension does at density 1, fontScale 1. */
@Composable
@ReadOnlyComposable
fun dimensionResource(id: Int): Dp = ShimResources.dimen(id).value.dp

@Composable
@ReadOnlyComposable
fun integerResource(id: Int): Int = ShimResources.integer(id)

@Composable
@ReadOnlyComposable
fun booleanResource(id: Int): Boolean = ShimResources.bool(id)

/** A vector drawable of res/drawable, converted by the generator from its XML into an ImageVector (bitmaps are not generated: they are refused there). */
@Composable
fun painterResource(id: Int): Painter = rememberVectorPainter(ShimResources.drawable(id))

/** ImageVector.vectorResource of androidx.compose.ui.res. */
@Composable
fun ImageVector.Companion.vectorResource(id: Int): ImageVector = ShimResources.drawable(id)
