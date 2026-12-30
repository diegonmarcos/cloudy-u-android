package com.diegonmarcos.cloudwebserver

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudwebserver.json.JSONObject
import com.diegonmarcos.cloudwebserver.ui.AdbLive
import com.diegonmarcos.cloudwebserver.ui.DRow
import com.diegonmarcos.cloudwebserver.ui.DenseCard
import com.diegonmarcos.cloudwebserver.ui.FrameHandle
import com.diegonmarcos.cloudwebserver.ui.Note
import com.diegonmarcos.cloudwebserver.ui.PageColumn
import com.diegonmarcos.cloudwebserver.ui.PlatformContext
import com.diegonmarcos.cloudwebserver.ui.VpnReading
import com.diegonmarcos.cloudwebserver.ui.WebserverShell
import com.diegonmarcos.cloudwebserver.ui.WebserverTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** #2490 the web page's root (WebMain, written by web-host/fleet-web.gradle, calls it): the same shell as MainActivity. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    remember {
        webDocuments = platform.docs
        val host = WebDevice(platform)
        device = host
        // the page's address (#<page id>) opens that page, as a launch intent does on the phone
        val id = start.orEmpty()
        val section = host.nav().sections.firstOrNull { s -> s.id == id || s.pages.any { it.id == id } }
        if (section != null) { LaunchTarget.section = section.id; LaunchTarget.page = id.takeIf { it != section.id } }
        host
    }
    CompositionLocalProvider(LocalAppPlatform provides platform) { WebserverTheme { WebserverShell() } }
}

private const val NEEDS_PHONE = "Needs the phone"

private class WebDevice(private val platform: AppPlatform) : DeviceHost {
    private fun doc(name: String) = JSONObject(platform.docs.require(name))

    override val port: Int get() = doc("runtime").optInt("port")

    /** The shell's banner over every page: what this is, and where the declared doors are. */
    override val coreFailure: String
        get() {
            val r = doc("runtime")
            val doors = listOf("admin API" to port, "diagnostics" to r.optJSONObject("diag")?.optInt("port"), "mesh" to r.optJSONObject("mesh")?.optInt("port"), "sshd" to r.optJSONObject("sshd")?.optInt("port"))
            return "Live data needs the phone: this web page reaches no server. Declared there, on the phone itself: " +
                doors.joinToString(", ") { "${it.first} :${it.second}" } + "."
        }

    override val adb: AdbSide = object : AdbSide {
        private val why = "$NEEDS_PHONE: the ADB channel runs on the device (Wireless debugging)."
        override val active: Boolean = true
        override fun readLive(ctx: PlatformContext) = AdbLive(false, null, null)
        override fun setKeepAlive(ctx: PlatformContext, on: Boolean) {}
        override fun startServer(ctx: PlatformContext): String = why
        override fun stopServer(ctx: PlatformContext): String = why

        @Composable
        override fun Page(page: String) {
            val label = nav().sections.flatMap { it.pages }.firstOrNull { it.id == page }?.label ?: page
            PageColumn("c3_adb_shell") { Needs("ADB Shell · $label", why) }
        }

        @Composable
        override fun HomeStatus(tick: Int, open: (String, String?) -> Unit, extra: @Composable ColumnScope.() -> Unit) {
            DenseCard("ADB shell", "c3_home_adb") {
                DRow("Owner", why, tag = "c3_home_adb_owner") { open(Decl.SECTION_ADB_SHELL, Decl.PAGE_ADB_STATUS) }
                extra()
            }
        }
    }

    override fun nav(): NavDecl {
        val ui = doc("ui")
        val bottom = ui.getJSONArray("bottom_nav")
        return NavDecl.parse(ui.getJSONArray("sections"), (0 until bottom.length()).joinToString(",") { bottom.optString(it) }, ui.optString("default_section"))
    }

    override fun readVpn(ctx: PlatformContext, decl: JSONObject) = VpnReading(false, null, "DOWN", "-", null, null, emptyList(), "", "", emptyList(), null, emptyList(), nowMs())

    @Composable
    override fun WebFrame(url: String, handle: FrameHandle, modifier: Modifier, onLocation: (String) -> Unit, onError: (String?) -> Unit, onLink: ((String) -> Unit)?) {
        Note("$NEEDS_PHONE: $url is served there, to the phone only.")
    }

    @Composable
    override fun AgentAccessCard() = Needs("Agent access (accessibility)", "$NEEDS_PHONE: it is Android's accessibility service.")

    @Composable
    override fun FleetTokenPage() = PageColumn("c3_cfg_fleet_token") { Needs("Fleet token", "$NEEDS_PHONE: the token is sealed in the Android Keystore and never leaves it for a web page.") }

    @Composable
    override fun DeviceAccessCards(page: String, tick: Int) = Needs("Device access", "$NEEDS_PHONE: the list is read from the fleet apps installed there.")
}

@Composable
private fun Needs(title: String, why: String) {
    DenseCard(title, "c3_needs_phone") { Note(why) }
}
