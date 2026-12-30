package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.WorkingDays
import com.diegonmarcos.cloudcalc.decide.JevFlow
import com.diegonmarcos.superapp.launcher.CHIP_GAP
import com.diegonmarcos.superapp.launcher.CompactTileCore
import com.diegonmarcos.superapp.launcher.TileGroupHeader
import com.diegonmarcos.superapp.launcher.TileSubgroupHeader
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

/** The APK's [CalcHost]: the fleet's tile grid, the Nutrition table and the decision summary. */
class AndroidCalcHost(private val ctx: Context) : CalcHost {
    @Composable override fun rememberHolidays(mode: Declarations.Mode): WorkingDays.Book? = rememberServed(mode.id) { holidayBook(ctx, mode) }
    @Composable override fun ToolView(mode: Declarations.Mode, view: String) = AndroidToolView(mode, view)
    override fun decisionSummary(json: String): String = JevFlow.summary(json)

    override val tileGap: Dp get() = CHIP_GAP
    @Composable override fun HomeTheme(palette: KitPalette, content: @Composable () -> Unit) = CloudKitTheme(palette) { content() }
    @Composable override fun GroupHeader(label: String, modifier: Modifier) = TileGroupHeader(label, modifier)
    @Composable override fun SubgroupHeader(label: String, modifier: Modifier) = TileSubgroupHeader(label, modifier)
    @Composable override fun Tile(id: String, label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) =
        CompactTileCore(id, label, onClick, modifier) { m, tint -> Icon(icon, contentDescription = null, tint = tint, modifier = m) }
}
