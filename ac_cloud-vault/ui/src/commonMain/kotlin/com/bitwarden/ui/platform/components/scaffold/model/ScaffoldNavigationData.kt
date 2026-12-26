package com.bitwarden.ui.platform.components.scaffold.model

import com.bitwarden.ui.platform.components.navigation.model.NavigationItem

/**
 * Model that contains all data related to navigation within a scaffold.
 */
data class ScaffoldNavigationData(
    val onNavigationClick: (NavigationItem) -> Unit,
    val navigationItems: List<NavigationItem>,
    val selectedNavigationItem: NavigationItem?,
    val shouldDimNavigation: Boolean,
)
