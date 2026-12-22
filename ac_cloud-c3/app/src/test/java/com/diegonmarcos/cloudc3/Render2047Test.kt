package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsConsoleBody
import com.diegonmarcos.cloudc3.pages.AnalyticsReport
import com.diegonmarcos.cloudc3.pages.AnalyticsTags
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import com.diegonmarcos.cloudc3.cloud.C3Date as LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2047 evidence renders (written to app/build/c3-1983/c3-2047-*.png, which the ship uploads): the new nav as the app declares it
 * (the island, Projects down to Mail-Topo, Network > VPN > Topo, Obsv: Health | Logs | Analytics) and the Analytics page drawn by the real
 * AnalyticsBody over the repository's own declaration. The Analytics render uses a fixture report (the JVM has no mesh); every value it shows
 * says so in its route line. The asserts are the proof; the pictures are best effort.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h1400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Render2047Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val palette = KitPalette(Color(0xFF0B0F14), Color(0xFF1B2430), Color.White, Color(0xFFB0BEC5), Color(0xFF4FC3F7), Color(0xFF37474F), Color.Black)

    private fun save(name: String) = runCatching {
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-1983").apply { mkdirs() }
        java.io.FileOutputStream(File(out, name)).use { compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val nav get() = Declarations.nav
    private fun page(sec: String, id: String): NavPage = nav.section(sec)!!.allPages().first { it.id == id }

    @Composable
    private fun Strip(title: String, pages: List<NavPage>, sel: String?) {
        Text(title, color = Color(0xFF90A4AE), fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
        NavBarTopSecondRow(pages = pages, selectedId = sel, onSelect = {}, underTopChrome = false)
    }

    @Test fun `the new nav renders as declared and is captured`() {
        val bar = nav.bottomSections()
        val projects = nav.section("projects")!!
        val unix = projects.groups.first { it.id == "prj-unix" }   // #2219 an area is a ROW: its projects are its pages
        val cloudy = page("projects", "prj-unix-cloudy")
        val services = page("projects", "prj-unix-cloudy_docs_services")
        val mailSvc = page("projects", "svc_mail")
        val mailTopo = page("projects", "mail")
        val vpnRow = nav.section("network")!!.groups.first { it.id == "home" }.pages
        val topo = page("network", "net")
        val ops = nav.section("ops")!!
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(Modifier.fillMaxSize().background(Color(0xFF0B0F14))) {
                    Strip("Bottom nav (#2047: Services -> Projects, Ops -> Obsv)", bar.map { NavPage(it.id, it.label, it.icon) }, "projects")
                    Strip("Projects rows (#2219: Home, then one row per area)", projects.groups.filter { !it.id.startsWith("apps_") }.map { NavPage(it.id, it.label, it.icon) }, "prj-unix")
                    Strip("Projects > Unix (its projects)", unix.pages, "prj-unix-cloudy")
                    Strip("Projects > Unix > Cloudy (Docs | Network | AGI)", cloudy.pages, "prj-unix-cloudy_docs")
                    Strip("... > Cloudy > Docs > Services (the former Services tab)", services.pages, "svc_mail")
                    Strip("... > Services > Mail", mailSvc.pages, "mail")
                    Strip("... > Mail > Mail-Topo (the former Ops > Mail)", mailTopo.pages, "mail_tables")
                    Strip("... > Mail > Containers", mailSvc.pages.first { it.label == "Containers" }.pages, "svc_mail_containers_table")
                    Strip("Network > Home row (ReadMe | Topo | Health)", vpnRow, "net")
                    Strip("Network > VPN > Topo (the former Ops > Network)", topo.pages, "net_wgmesh")
                    Strip("Obsv (was Ops)", ops.pages, "analytics")
                    Strip("Obsv > Logs (was Obsv > Obsv)", ops.pages.first { it.id == "obs" }.pages, "obs_logs")
                    Strip("Obsv > Analytics views (#2105: one console, Matomo | Umami | Both are its sources)", AnalyticsFixtures.console.views.map { NavPage(it.id, it.label, it.icon) }, "overview")
                }
            }
        }
        compose.onNodeWithText("Topo").assertExists()
        compose.onNodeWithText("Mail-Topo").assertExists()
        compose.onAllNodesWithText("Analytics").onFirst().assertExists()  // Obsv > Analytics and the Cloudy Analytics service
        save("c3-2047-nav.png")
    }

    private val decl get() = AnalyticsFixtures.decl
    private val endpoints = listOf(Analytics.Endpoint("http://<routes.json private_url>/mcp", false, "mesh"), Analytics.Endpoint("https://<routes.json public_url>/mcp", true, "public"))

    @Test fun `the Analytics page renders the declared reports and is captured`() {
        // #2105 the page is the console: the Matomo source on Overview, then the Audience view (fixture reads, the JVM has no mesh)
        val st = AnalyticsFixtures.state("matomo", "overview")
        compose.setContent {
            CloudKitTheme(palette) { Column(Modifier.background(Color(0xFF0B0F14))) { AnalyticsConsoleBody(decl, AnalyticsFixtures.console, endpoints, st, AnalyticsFixtures.window) } }
        }
        compose.onNodeWithTag(AnalyticsTags.kpi("infra.matomo.visits"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(AnalyticsTags.range("last30"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(AnalyticsTags.period("month"), useUnmergedTree = true).assertExists()
        compose.runOnIdle { st.view = "audience" }
        compose.onNodeWithTag(AnalyticsTags.breakdown("countries"), useUnmergedTree = true).assertExists()
        save("c3-2047-analytics-matomo.png")
    }

    @Test fun `the Analytics page states why a source did not answer`() {
        val why = "no route answered: mesh http://c3-services-mcp.../mcp: UnknownHostException (not on the mesh); public https://.../mcp: no Authelia bearer on this device"
        val st = AnalyticsFixtures.state("umami", "audience", why = why)
        compose.setContent {
            CloudKitTheme(palette) { Column(Modifier.background(Color(0xFF0B0F14))) { AnalyticsConsoleBody(decl, AnalyticsFixtures.console, emptyList(), st, AnalyticsFixtures.window) } }
        }
        // #2047 Umami cities is served (infra.umami.metrics type city): its section states why it was not read
        compose.onNodeWithTag(AnalyticsTags.breakdown("cities"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("${AnalyticsTags.breakdown("cities")}:error", useUnmergedTree = true).assertExists()
        save("c3-2047-analytics-umami-unreachable.png")
    }
}
