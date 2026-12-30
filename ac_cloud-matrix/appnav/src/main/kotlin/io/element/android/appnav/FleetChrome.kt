/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.appnav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import io.element.android.compound.theme.ElementTheme

private const val CHATS = "chats"
private const val CONFIGS = "configs"

/** "configs" is Element's own settings flow, shown under Settings > Apps Configs, so Home does not list it. */
private val SECTIONS = listOf(NavSection(CHATS, "Chats", "chat"), NavSection(CONFIGS, "Configs", "configs"))

/**
 * #2484 the fleet's shared first row (Url | Home AI Settings), Home grid and inline Settings around the chat list and Element's
 * settings. On every other screen ([shown] false) the row is away; the content stays composed either way.
 */
@Composable
internal fun FleetChrome(
    shown: Boolean,
    inSettings: Boolean,
    onChats: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val current = SECTIONS.first { it.id == if (inSettings) CONFIGS else CHATS }
    NavBarTopFirstRowScaffold(
        title = current.label,
        hierarchy = if (shown) titleHierarchy(current, null) else emptyList(),
        onNavigate = { if (it.sectionId == CHATS) onChats() else onSettings() },
        onAccount = rememberAccountLauncher(),
        onConfigs = { if (!inSettings) onSettings() },
        modifier = if (shown) modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)) else modifier,
        barVisible = shown,
        sections = SECTIONS,
        bottomPages = SECTIONS.filter { it.id != CONFIGS },
        defaultSection = CHATS,
        dark = !ElementTheme.isLightTheme,
        content = content,
    )
}
