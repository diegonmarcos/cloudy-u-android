package org.fossify.phone.configs

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.fleetconfigs.FleetAboutPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTags
import com.diegonmarcos.superapp.fleetconfigs.FleetGeneralPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.perms.AppPermsSection
import com.diegonmarcos.superapp.perms.PermsStyle
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.fossify.phone.perms.DialerPermsRows
import org.fossify.phone.sim.SimGrant
import kotlinx.coroutines.launch
import org.fossify.phone.BuildConfig
import org.fossify.phone.activities.SettingsActivity
import org.fossify.phone.sim.SimCardsPage
import org.fossify.phone.sim.SimStatusPage
import org.fossify.phone.sim.SimUsagePage

/**
 * #1415 THE Configs of Cloud Dialer, the only one: the top bar's Configs icon opens it (MainActivity's onConfigs), nothing
 * else does. Its pages are tabs in the top nav bar (libs:ui-nav-bars NavBarTopSecondRow, as in every app), declared in
 * build.json::configs_pages.top_nav and baked as BuildConfig.CONFIGS_TOP_NAV: General | Perms | SIM | Status | Usage | About.
 * General and About are the shared Configs v2 pages, Perms is libs:perms' AppPermsSection, SIM / Status / Usage are
 * org.fossify.phone.sim's pages on the shared rows and tables. Back (the arrow or the system back) closes it.
 */
class DialerConfigsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val start = intent.getStringExtra(EXTRA_PAGE)
        val highlight = intent.getStringArrayExtra(EXTRA_HIGHLIGHT)?.toSet().orEmpty()
        setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                DialerConfigsScreen(dark, start, highlight, onBack = { finish() }, onAppSettings = { startActivity(Intent(this, SettingsActivity::class.java)) })
            }
        }
    }

    companion object {
        const val EXTRA_PAGE = "dialer_configs_page"
        /** #2102 the Perms rows to draw first and bold (catalogue ids, or the vault row id): a SIMs page "needs ..." line links to its row. */
        const val EXTRA_HIGHLIGHT = "dialer_configs_highlight"
        const val TAG_SCREEN = "dialer_configs"
        const val TAG_BACK = "dialer_configs_back"

        fun intent(context: Context, page: String? = null, highlight: Collection<String> = emptyList()): Intent =
            Intent(context, DialerConfigsActivity::class.java).apply {
                if (page != null) putExtra(EXTRA_PAGE, page)
                if (highlight.isNotEmpty()) putExtra(EXTRA_HIGHLIGHT, highlight.toTypedArray())
            }
    }
}

/** build.json::configs_pages.top_nav, as baked: "id:Label:icon,...". */
object DialerConfigsPages {
    val ORDER: List<String> = listOf("sim", "status", "usage", "general", "perms", "about")

    fun parse(baked: String): List<NavPage> = baked.split(',').mapNotNull { e ->
        val p = e.split(':')
        if (p.size == 3 && p[0].isNotBlank()) NavPage(p[0], p[1], p[2]) else null
    }

    /** #1852 the strip: build.json's top_nav through the fleet tail, [SIM, Status, Usage] | General, Agents, Perms, Logcat, X-Ray App, About. */
    val pages: List<NavPage> by lazy { com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(parse(BuildConfig.CONFIGS_TOP_NAV)) }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DialerConfigsScreen(dark: Boolean, start: String?, highlight: Set<String>, onBack: () -> Unit, onAppSettings: () -> Unit) {
    val c = ThemeBackground.colors(dark)
    val pages = DialerConfigsPages.pages
    val generalScroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(pages.firstOrNull { it.id == start }?.id ?: pages.first().id) }
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.top, c.bottom)))
            .semantics { testTagsAsResourceId = true }.testTag(DialerConfigsActivity.TAG_SCREEN)
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "Back" }.testTag(DialerConfigsActivity.TAG_BACK),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = c.ink) }
            Text(
                "Configs ▸ " + (pages.firstOrNull { it.id == selected }?.label ?: ""),
                // As the shared screen: a tap on General's title scrolls back up to the anchor grid (the walk relies on it).
                Modifier.padding(start = 4.dp).clickable(enabled = selected == "general") { scope.launch { generalScroll.scrollTo(0) } }
                    .semantics { heading() }.testTag(FleetConfigsTags.TITLE),
                color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        NavBarTopSecondRow(
            pages = pages, selectedId = selected, onSelect = { selected = it.id }, dark = dark,
            underTopChrome = false, compact = false, hidden = false,
        )
        // The shared page tags (fleetcfg_general / fleetcfg_about) on those two tabs: the runtime nav walk checks them there.
        val pageTag = when (selected) { "general" -> FleetConfigsTags.GENERAL; "about" -> FleetConfigsTags.ABOUT; else -> "dialer_cfg_$selected" }
        Box(Modifier.fillMaxSize().testTag(pageTag)) {
            when (selected) {
                "general" -> FleetGeneralPage(FleetConfigs.current, dark, c, onAppConfigs = onAppSettings, scroll = generalScroll)
                "perms" -> PermsPage(c, highlight)
                "sim" -> SimCardsPage(c)
                "status" -> SimStatusPage(c)
                "usage" -> SimUsagePage(c)
                // About scrolls itself.
                "about" -> FleetAboutPage(FleetConfigs.current, c)
                // #1630 the opt-in tail tabs (libs:fleetconfigs-agents / -logcat / -xray)
                "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications" -> com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(selected, dark)   // #2031 Cache & Data, right before Perms
            }
        }
    }
}

@Composable
private fun PermsPage(c: com.diegonmarcos.superapp.themebg.ThemeColors, highlight: Set<String>) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // #2102 the vault grant row: asked from here, served by Cloud Account in the background (no jump to its screens)
    var grant by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(tick) { grant = withContext(Dispatchers.IO) { SimGrant.held(ctx) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).testTag("dialer_cfg_perms")) {
        AppPermsSection(
            tick, PermsStyle(ink = c.ink, dim = c.inkDim, accent = c.accent), highlight = highlight,
            extra = listOf(DialerPermsRows.simSecrets(grant)),
            onExtra = { scope.launch { grant = withContext(Dispatchers.IO) { SimGrant.request(ctx) } } },
        )
    }
}
