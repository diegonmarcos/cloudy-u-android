package com.diegonmarcos.cloudwebserver

import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudwebserver.json.JSONObject
import com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide
import com.diegonmarcos.cloudwebserver.ui.AdbLive
import com.diegonmarcos.cloudwebserver.ui.FrameHandle
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** #2490 the phone behind the shared pages: the Rust core, the ADB owner side, the VPN engine, the keystore and the system web view. */
object AndroidDevice : DeviceHost {
    override val port: Int get() = Core.port
    override val coreFailure: String? get() = (Core.state as? Core.CoreState.Failed)?.reason

    override val adb: AdbSide = object : AdbSide {
        override val active: Boolean get() = AdbOwnerSide.active
        override fun readLive(ctx: Context): AdbLive = AdbOwnerSide.readLive(ctx)
        override fun setKeepAlive(ctx: Context, on: Boolean) { AdbOwnerSide.setKeepAlive(ctx, on) }
        override fun startServer(ctx: Context): String = AdbOwnerSide.startServer(ctx)
        override fun stopServer(ctx: Context): String = AdbOwnerSide.stopServer(ctx)
        @Composable override fun Page(page: String) = AdbOwnerSide.Page(page)
        @Composable override fun HomeStatus(tick: Int, open: (String, String?) -> Unit, extra: @Composable ColumnScope.() -> Unit) = AdbOwnerSide.HomeStatus(tick, open, extra)
    }

    /** The sections come from the Rust core (its copy of build.json::ui.sections); without it the bar still draws the declared bottom ids. */
    override fun nav(): NavDecl {
        val bottom = BuildConfig.UI_BOTTOM_NAV
        return runCatching { NavDecl.parse(Core.uiSections() ?: error("no core"), bottom, BuildConfig.UI_DEFAULT_SECTION) }.getOrNull()
            ?.takeIf { it.sections.isNotEmpty() }
            ?: NavDecl.parse(org.json.JSONArray(bottom.split(',').filter { it.isNotBlank() }.map { org.json.JSONObject().put("id", it).put("label", it) }), bottom, BuildConfig.UI_DEFAULT_SECTION)
    }

    override fun readVpn(ctx: Context, decl: JSONObject) = com.diegonmarcos.cloudwebserver.ui.VpnReader.read(ctx, decl)

    @Composable
    override fun WebFrame(url: String, handle: FrameHandle, modifier: Modifier, onLocation: (String) -> Unit, onError: (String?) -> Unit, onLink: ((String) -> Unit)?) =
        com.diegonmarcos.cloudwebserver.ui.PhoneWebFrame(url, handle, modifier, onLocation, onError, onLink)

    @Composable override fun AgentAccessCard() = com.diegonmarcos.cloudwebserver.ui.PhoneAgentAccessCard()
    @Composable override fun FleetTokenPage() = com.diegonmarcos.cloudwebserver.ui.PhoneFleetTokenPage()
    @Composable override fun DeviceAccessCards(page: String, tick: Int) = com.diegonmarcos.cloudwebserver.ui.PhoneDeviceAccessCards(page, tick)
}
