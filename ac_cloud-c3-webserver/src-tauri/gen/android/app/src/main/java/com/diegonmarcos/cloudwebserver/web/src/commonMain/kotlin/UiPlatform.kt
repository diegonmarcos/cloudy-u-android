package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.cloudwebserver.formatTime
import com.diegonmarcos.cloudwebserver.nowMs

// #2490 what the shared pages ask the platform underneath the UI.

/** The phone's Context; in the browser an empty handle. */
expect abstract class PlatformContext

@Composable
expect fun platformContext(): PlatformContext

expect fun toast(ctx: PlatformContext, text: String)

expect fun copyText(ctx: PlatformContext, label: String, text: String)

/** The remembered link choice per link type (Configs > Links): [value] null forgets it. */
expect fun linkPrefGet(ctx: PlatformContext, type: String): String?

expect fun linkPrefPut(ctx: PlatformContext, type: String, value: String?)

/** #1845 Export to Md: the text leaves the app as a .md file (the phone's share sheet, the browser's download). */
expect fun shareMarkdown(ctx: PlatformContext, text: String, name: String = "cloud-c3-webserver-home-" + formatTime("yyyyMMdd-HHmmss", nowMs()) + ".md")

@Composable
expect fun PlatformBack(onBack: () -> Unit)
