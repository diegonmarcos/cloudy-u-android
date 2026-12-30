package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudwebserver.AdbSide
import com.diegonmarcos.cloudwebserver.device

// #2490 the pages' names for the host's parts, so a page reads the same on every platform.

val AdbOwnerSide: AdbSide get() = device.adb

/** The controls a toolbar needs on an open frame (back, reload), filled in once the view exists. */
class FrameHandle {
    var view: Any? = null
    var goBack: () -> Boolean = { false }
    var doReload: () -> Unit = {}
    fun back(): Boolean = view != null && goBack()
    fun reload() { if (view != null) doReload() }
}

@Composable
fun WebFrame(url: String, handle: FrameHandle, modifier: Modifier = Modifier, onLocation: (String) -> Unit = {}, onError: (String?) -> Unit = {}, onLink: ((String) -> Unit)? = null) {
    device.WebFrame(url, handle, modifier, onLocation, onError, onLink)
}

@Composable
fun AgentAccessCard() = device.AgentAccessCard()

@Composable
fun FleetTokenPage() = device.FleetTokenPage()

@Composable
fun DeviceAccessCards(page: String, tick: Int) = device.DeviceAccessCards(page, tick)
