package com.diegonmarcos.cloudwiki.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.FleetTheme

/** Dark is the fleet default (#336): libs:ui-kit's CloudKitTheme over the palette of res/values/colors.xml, the one place it is spelled. */
@Composable
fun AppTheme(content: @Composable () -> Unit) = FleetTheme(content)
