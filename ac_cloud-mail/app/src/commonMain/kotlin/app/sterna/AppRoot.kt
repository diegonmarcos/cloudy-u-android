package app.sterna

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.sterna.ui.rss.AlertsRoute
import app.sterna.ui.theme.PelagicColorScheme
import app.sterna.ui.theme.ProvideDenseTouchTargets
import app.sterna.ui.theme.SternaTypography
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetPage

/**
 * #2355 the web build's root (build.json::web.entry, partial mode): one page of build.json::ui per call, in the app's default
 * Cloud Dark look. Only the pages listed in web.screens_on_web reach here; the generated page lists every other one as on the
 * APK only.
 */
@Composable
fun AppRoot(platform: AppPlatform, page: String) {
    MaterialTheme(colorScheme = PelagicColorScheme, typography = SternaTypography) {
        ProvideDenseTouchTargets {
            when (page) {
                "rss" -> AlertsRoute(platform, Modifier.fillMaxSize().fleetPage("rss"))
                else -> error("page $page is listed in web.screens_on_web but AppRoot draws no screen for it")
            }
        }
    }
}
