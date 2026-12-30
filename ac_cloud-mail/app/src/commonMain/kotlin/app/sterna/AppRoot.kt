package app.sterna

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import app.sterna.ui.theme.PelagicColorScheme
import app.sterna.ui.theme.ProvideDenseTouchTargets
import app.sterna.ui.theme.SternaTypography
import app.sterna.web.WebShell
import com.diegonmarcos.fleet.platform.AppPlatform

/**
 * #2490 the web build's root: every page of build.json::ui, in the app's default Cloud Dark look. [start] is a page id (the address
 * hash); null opens the default section's first page.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    MaterialTheme(colorScheme = PelagicColorScheme, typography = SternaTypography) {
        ProvideDenseTouchTargets { WebShell(platform, start) }
    }
}
