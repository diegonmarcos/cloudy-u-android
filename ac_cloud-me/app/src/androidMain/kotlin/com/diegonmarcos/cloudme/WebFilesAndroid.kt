package com.diegonmarcos.cloudme

internal actual val webFiles: WebFiles? = null

@androidx.compose.runtime.Composable
internal actual fun WebWalletScroll(platform: com.diegonmarcos.fleet.platform.AppPlatform, page: String): Unit =
    error("the web page's Scroll: the phone draws it with WalletAndroidEnv")

internal actual fun installLocalZone() = Unit

internal actual fun webSavePng(matrix: Array<BooleanArray>, name: String): String? = null
