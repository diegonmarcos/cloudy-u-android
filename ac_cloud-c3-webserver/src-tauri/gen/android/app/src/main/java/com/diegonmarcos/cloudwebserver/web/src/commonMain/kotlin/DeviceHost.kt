package com.diegonmarcos.cloudwebserver

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudwebserver.json.JSONObject
import com.diegonmarcos.cloudwebserver.ui.AdbLive
import com.diegonmarcos.cloudwebserver.ui.FrameHandle
import com.diegonmarcos.cloudwebserver.ui.PlatformContext
import com.diegonmarcos.cloudwebserver.ui.VpnReading
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** #2490 the ADB owner side as the pages see it (the app's owner / dormant AdbOwnerSide; the browser has none). */
interface AdbSide {
    val active: Boolean
    fun readLive(ctx: PlatformContext): AdbLive
    fun setKeepAlive(ctx: PlatformContext, on: Boolean)
    fun startServer(ctx: PlatformContext): String
    fun stopServer(ctx: PlatformContext): String
    @Composable fun Page(page: String)
    @Composable fun HomeStatus(tick: Int, open: (String, String?) -> Unit, extra: @Composable ColumnScope.() -> Unit)
}

/** #2490 the parts of the pages that are the phone itself (the core, the engine, the keystore, the system web view), installed by the host. */
interface DeviceHost {
    val port: Int
    val coreFailure: String?
    val adb: AdbSide
    fun nav(): NavDecl
    fun readVpn(ctx: PlatformContext, decl: JSONObject): VpnReading
    @Composable fun WebFrame(url: String, handle: FrameHandle, modifier: Modifier, onLocation: (String) -> Unit, onError: (String?) -> Unit, onLink: ((String) -> Unit)?)
    @Composable fun AgentAccessCard()
    @Composable fun FleetTokenPage()
    @Composable fun DeviceAccessCards(page: String, tick: Int)
}

lateinit var device: DeviceHost

/** #1682 P4 the section a launch asks for (MainActivity fills it from the intent, the web page from its address). */
object LaunchTarget {
    var section by mutableStateOf<String?>(null)
    var page by mutableStateOf<String?>(null)
}
