package com.diegonmarcos.superapp.system

import android.content.Context
import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.boards.StatusGroups
import com.diegonmarcos.superapp.launcher.DropdownGroup

/**
 * The right-hand status bar dropdowns' declared groups. #2033: a THIN REFERENCE. The group blocks are drawn by Notify > Boards
 * ([StatusGroups], the Device and Battery tables); nothing here reads a value or lists a field.
 */
object StatusDropdowns {
    const val REFRESH_MS = StatusGroups.REFRESH_MS
    const val SYSTEM = StatusGroups.SYSTEM
    const val BATTERY = StatusGroups.BATTERY
    const val HEADER = StatusGroups.HEADER
    fun isMacro(g: DropdownGroup) = StatusGroups.isMacro(g)

    /** The declared groups of dropdown [id] (empty when the build declares none). */
    fun groups(id: String): List<DropdownGroup> = StatusGroups.groups(id)

    /** Every declared group of the System dropdown, in declared order. */
    @Composable
    fun SystemGroupsView(ctx: Context) = StatusGroups.Groups(ctx, SYSTEM, "sysdd")

    /** The two since-last-charge sections that follow the battery table's own (Usage Infos, then Per-App Usage). */
    @Composable
    fun BatterySinceCharge(ctx: Context) = StatusGroups.Groups(ctx, BATTERY, "batdd")
}
