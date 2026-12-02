package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.boards.battery.BatteryBoardTable
import com.diegonmarcos.superapp.boards.device.DeviceBoardTable
import com.diegonmarcos.superapp.boards.network.NetworkBoardTable
import com.diegonmarcos.superapp.boards.tasks.TasksBoardTable
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.notificationcenter.BadgeDeclaration
import com.diegonmarcos.superapp.notificationcenter.BadgeServices

/** #2017 Test tags of the boards that draw another surface's own view. */
internal object BoardStatusTags {
    fun dropdown(id: String) = "board:dropdown:$id"
    fun badge(id: String) = "board:badge:$id"
    fun badgeMissing(id: String) = "board:badge-missing:$id"
}

/**
 * #2033 (was #2017) A board that IS a status bar dropdown's table. [dropdown] names the table: left_network = the whole Network
 * table, right_system = the Resources-Device table, right_battery = the Battery table (estimate block and since-last-charge
 * groups), tasks_popup = the clock chip's Tasks table. Each is ONE implementation owned by Notify > Boards (boards/network,
 * boards/device, boards/battery, boards/tasks); the launcher's dropdown of the same name is a thin reference that draws the very
 * same composable in its own scrolling bubble.
 */
@Composable
internal fun BoardStatusDropdownBody(dropdown: String, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    if (dropdown !in BoardDropdowns.ALL) { AggCaption(stringResource(R.string.board_dropdown_undeclared, dropdown)); return }
    Column(Modifier.fillMaxWidth().testTag(BoardStatusTags.dropdown(dropdown))) {
        when (dropdown) {
            BoardDropdowns.NETWORK -> NetworkBoardTable.NetworkBoard()
            BoardDropdowns.DEVICE -> DeviceBoardTable.DeviceBoard()
            BoardDropdowns.BATTERY -> BatteryBoardTable.BatteryBoard(openStats = { com.diegonmarcos.superapp.batterystats.BatteryStatsPage.open(ctx) })
            BoardDropdowns.TASKS -> TasksBoardTable.TasksBoard()
        }
    }
}

/** #2033 The dropdown tables a board can be, by the id build.json names (home_status_bar.dropdowns ids, and the tasks_popup block). */
internal object BoardDropdowns {
    const val NETWORK = "left_network"
    const val DEVICE = "right_system"
    const val BATTERY = "right_battery"
    const val TASKS = "tasks_popup"
    val ALL = listOf(NETWORK, DEVICE, BATTERY, TASKS)
}

/**
 * #2017 A badge's own card on a board (Markets, AI): the data [BadgeCardData] reads for that badge and the one card Notify >
 * Persistents draws for it ([BadgeCard]). Nothing is computed here: a badge that is off, or that has read nothing, shows its own
 * status sentence; a badge id build.json does not declare says so.
 */
@Composable
internal fun BoardBadgeBody(badgeId: String) {
    val ctx = LocalContext.current
    val badge = remember(badgeId) { BadgeDeclaration.resolve(BadgeServices.declared, badgeId) }
    if (badge == null) {
        AggCaption(stringResource(R.string.board_badge_undeclared, badgeId), Modifier.testTag(BoardStatusTags.badgeMissing(badgeId)))
        return
    }
    val data = remember(badge.id) { BadgeCardData.read(ctx, badge) }
    Column(Modifier.fillMaxWidth().testTag(BoardStatusTags.badge(badge.id))) { BadgeCard(data) }
}
