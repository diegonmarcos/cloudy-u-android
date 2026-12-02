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
import com.diegonmarcos.superapp.network.NetworkInfoPopup
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.notificationcenter.BadgeDeclaration
import com.diegonmarcos.superapp.notificationcenter.BadgeServices
import com.diegonmarcos.superapp.system.StatusDropdowns
import com.diegonmarcos.superapp.ui.KitBubble

/** #2017 Test tags of the boards that draw another surface's own view. */
internal object BoardStatusTags {
    fun dropdown(id: String) = "board:dropdown:$id"
    fun badge(id: String) = "board:badge:$id"
    fun badgeMissing(id: String) = "board:badge-missing:$id"
}

/**
 * #2017 A status bar dropdown drawn on its board: the very composable the dropdown draws, in the dropdown's own bubble, reading
 * the same provider (boards/DeviceStatusSource) and the same declared groups (build.json home_status_bar). [dropdown] is the
 * declared dropdown id: left_network = the Network table, right_battery = the since-last-charge groups.
 */
@Composable
internal fun BoardStatusDropdownBody(dropdown: String, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    when (dropdown) {
        "left_network" -> KitBubble(Modifier.fillMaxWidth().testTag(BoardStatusTags.dropdown(dropdown))) {
            NetworkInfoPopup.NetworkTable(ctx) { onOpen("page:config/perms") }
        }
        StatusDropdowns.BATTERY -> KitBubble(Modifier.fillMaxWidth().testTag(BoardStatusTags.dropdown(dropdown))) {
            StatusDropdowns.BatterySinceCharge(ctx)
        }
        else -> AggCaption(stringResource(R.string.board_dropdown_undeclared, dropdown))
    }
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
