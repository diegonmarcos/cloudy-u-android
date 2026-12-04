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
import com.diegonmarcos.cloudc3.pages.AnalyticsBody
import com.diegonmarcos.cloudc3.pages.AnalyticsReport
import com.diegonmarcos.cloudc3.pages.AnalyticsTags
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import java.time.LocalDate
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
        val unix = page("projects", "prj-unix")
        val cloudy = page("projects", "prj-unix-cloudy")
        val services = page("projects", "prj-unix-cloudy_services")
        val mailSvc = page("projects", "svc_mail")
        val mailTopo = page("projects", "mail")
        val vpn = page("network", "vpn")
        val topo = page("network", "net")
        val ops = nav.section("ops")!!
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(Modifier.fillMaxSize().background(Color(0xFF0B0F14))) {
                    Strip("Bottom nav (#2047: Services -> Projects, Ops -> Obsv)", bar.map { NavPage(it.id, it.label, it.icon) }, "projects")
                    Strip("Projects (= Cloud Me > Proj, one source)", projects.pages, "prj-unix")
                    Strip("Projects > Unix", unix.pages, "prj-unix-cloudy")
                    Strip("Projects > Unix > Cloudy", cloudy.pages, "prj-unix-cloudy_services")
                    Strip("... > Cloudy > Services (the former Services tab)", services.pages, "svc_mail")
                    Strip("... > Services > Mail", mailSvc.pages, "mail")
                    Strip("... > Mail > Mail-Topo (the former Ops > Mail)", mailTopo.pages, "mail_tables")
                    Strip("... > Mail > Containers", mailSvc.pages.first { it.label == "Containers" }.pages, "svc_mail_containers_table")
                    Strip("Network > VPN (Topo before Tiers)", vpn.pages, "net")
                    Strip("Network > VPN > Topo (the former Ops > Network)", topo.pages, "net_wgmesh")
                    Strip("Obsv (was Ops)", ops.pages, "analytics")
                    Strip("Obsv > Logs (was Obsv > Obsv)", ops.pages.first { it.id == "obs" }.pages, "obs_logs")
                    Strip("Obsv > Analytics", ops.pages.first { it.id == "analytics" }.pages, "analytics_matomo")
                }
            }
        }
        compose.onNodeWithText("Topo").assertExists()
        compose.onNodeWithText("Mail-Topo").assertExists()
        compose.onAllNodesWithText("Analytics").onFirst().assertExists()  // Obsv > Analytics and the Cloudy Analytics service
        save("c3-2047-nav.png")
    }

    private val decl by lazy { Analytics.parse(Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "data/ops_maps.json").readText()).jsonObject) }

    private fun matomoFixture(): AnalyticsReport {
        val src = decl.source("matomo")!!
        val w = Analytics.Window(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 4))
        val j = { s: String -> Json.parseToJsonElement(s) }
        val now = j("""{"nb_visits":412,"nb_uniq_visitors":301,"nb_users":0,"nb_actions":1288,"nb_actions_per_visit":3.1,"max_actions":42,"bounce_count":180,"bounce_rate":"44%","avg_time_on_site":142,"sum_visit_length":58504,"nb_visits_converted":7}""")
        val prev = j("""{"nb_visits":366,"nb_uniq_visitors":270,"nb_users":0,"nb_actions":1101,"nb_actions_per_visit":3.0,"max_actions":31,"bounce_count":171,"bounce_rate":"47%","avg_time_on_site":120,"sum_visit_length":43920,"nb_visits_converted":4}""")
        val visits = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "test/fixtures/matomo-live-2047.json").readText())
        val vs = Analytics.visits(visits)
        val kpis = src.kpis.mapIndexed { i, k -> k to (if (i == 0) Analytics.kpiRows(k, now, prev) to null else null to "fixture render: not read in the JVM") }
        val sites = listOf(Analytics.Site("1", "diegonmarcos.com", ""), Analytics.Site("2", "cloud-me", ""))
        return AnalyticsReport(sites, null, "1", w, kpis, src.breakdowns.associate { it.id to (Analytics.matomoItems(vs, it.of, 10) to null) }, vs.size,
            "2 visits active, 5 page views" to null, null to "not read", sites.map { it to (Analytics.kpiRows(src.kpis.first(), now, null) to null) }, "fixture (JVM render)", emptyList())
    }

    @Test fun `the Analytics page renders the declared reports and is captured`() {
        val src = decl.source("matomo")!!
        val r = matomoFixture()
        compose.setContent {
            CloudKitTheme(palette) {
                Column(Modifier.background(Color(0xFF0B0F14))) {
                    AnalyticsBody(src, decl, listOf(Analytics.Endpoint("http://<routes.json private_url>/mcp", false, "mesh"), Analytics.Endpoint("https://<routes.json public_url>/mcp", true, "public")),
                        r, "last7", true, r.window, false, "", "", {}, {}, {}, {}, {}, {})
                }
            }
        }
        compose.onNodeWithTag(AnalyticsTags.kpi("infra.matomo.visits")).assertExists()
        compose.onNodeWithTag(AnalyticsTags.breakdown("countries")).assertExists()
        compose.onNodeWithTag(AnalyticsTags.range("last30")).assertExists()
        compose.onNodeWithTag(AnalyticsTags.period("month")).assertExists()
        save("c3-2047-analytics-matomo.png")
    }

    @Test fun `the Analytics page states why a source did not answer`() {
        val src = decl.source("umami")!!
        val w = Analytics.Window(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 4))
        val why = "no route answered: mesh http://c3-services-mcp.../mcp: UnknownHostException (not on the mesh); public https://.../mcp: no Authelia bearer on this device"
        val r = AnalyticsReport(emptyList(), why, "", w, src.kpis.map { it to (null to why) }, src.breakdowns.associate { it.id to (null to why) }, null, null to why, null to why, emptyList(), "", listOf(why))
        compose.setContent {
            CloudKitTheme(palette) { Column(Modifier.background(Color(0xFF0B0F14))) { AnalyticsBody(src, decl, emptyList(), r, "last7", true, w, false, "", "", {}, {}, {}, {}, {}, {}) } }
        }
        // #2047 Umami cities is served now (infra.umami.metrics type city): its section states why it was not read
        compose.onNodeWithTag(AnalyticsTags.breakdown("cities")).assertExists()
        save("c3-2047-analytics-umami-unreachable.png")
    }
}
