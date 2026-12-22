package com.diegonmarcos.superapp.uiicons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/** #2216 the Android side of the filled-glyph seam declared in UiIcons.kt ([UiIcons.filled]): the androidx.compose.material.icons object itself, so the APK draws what it drew before. */
internal fun filledGlyph(name: String): ImageVector = when (name) {
    "Storage" -> Icons.Filled.Storage
    "AutoAwesome" -> Icons.Filled.AutoAwesome
    "ArrowDropDown" -> Icons.Filled.ArrowDropDown
    "AccountCircle" -> Icons.Filled.AccountCircle
    "Security" -> Icons.Filled.Security
    "MoreVert" -> Icons.Filled.MoreVert
    "Menu" -> Icons.Filled.Menu
    "Tune" -> Icons.Filled.Tune
    "Storefront" -> Icons.Filled.Storefront
    "Star" -> Icons.Filled.Star
    "Settings" -> Icons.Filled.Settings
    "Notifications" -> Icons.Filled.Notifications
    "Lock" -> Icons.Filled.Lock
    "Link" -> Icons.Filled.Link
    "Language" -> Icons.Filled.Language
    "Info" -> Icons.Filled.Info
    "Hub" -> Icons.Filled.Hub
    "History" -> Icons.Filled.History
    "Dashboard" -> Icons.Filled.Dashboard
    "Code" -> Icons.Filled.Code
    "Cloud" -> Icons.Filled.Cloud
    "Build" -> Icons.Filled.Build
    "BugReport" -> Icons.Filled.BugReport
    "BatteryChargingFull" -> Icons.Filled.BatteryChargingFull
    "Apps" -> Icons.Filled.Apps
    "Add" -> Icons.Filled.Add
    else -> throw IllegalArgumentException("UiIcons.filled: no Material filled glyph $name in the seam (add it to FilledAndroid.kt and FilledWasm.kt)")
}

/** #2216 the Android side of [UiIcons.filledMirrored]: Icons.AutoMirrored.Filled. */
internal fun filledMirroredGlyph(name: String): ImageVector = when (name) {
    "ViewQuilt" -> Icons.AutoMirrored.Filled.ViewQuilt
    "MenuBook" -> Icons.AutoMirrored.Filled.MenuBook
    "ArrowBack" -> Icons.AutoMirrored.Filled.ArrowBack
    else -> throw IllegalArgumentException("UiIcons.filledMirrored: no auto-mirrored glyph $name in the seam (add it to FilledAndroid.kt and FilledWasm.kt)")
}
