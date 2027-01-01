package com.diegonmarcos.cloudsocials

import android.content.Context
import android.graphics.BitmapFactory
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import java.io.IOException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual fun platformNavDecl(): NavDecl =
    NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)

internal actual fun platformOpenFleetConfigs(ctx: FleetContext): Boolean {
    FleetConfigsEntries.open(ctx, FleetConfigsPage.General)
    return true
}

internal actual fun storesAreSeparate(): Boolean =
    runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)

/** The fleet's one WebView factory, bound to the account's named WebView profile (its own cookies and storage) before anything else. */
internal actual fun accountWebHost(store: String, url: String): WebHost = object : WebHost {
    override val url = url

    override fun create(context: Any): Any =
        CloudWeb.create(context as Context, WebProfile.WEB_WORLD, prepare = { bind(it, store) }).apply { loadUrl(url) }
}

private fun bind(view: WebView, store: String) {
    if (!storesAreSeparate()) return
    ProfileStore.getInstance().getOrCreateProfile(store)
    WebViewCompat.setProfile(view, store)
}

internal actual fun signedIn(store: String, url: String, cookie: String): Boolean? {
    if (!storesAreSeparate()) return null
    return runCatching {
        val jar = ProfileStore.getInstance().getOrCreateProfile(store).cookieManager
        jar.getCookie(url).orEmpty().split(';').any { it.trim().startsWith("$cookie=") }
    }.getOrNull()
}

internal actual suspend fun loadImage(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    try {
        URL(url).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    } catch (_: IOException) {
        null
    }
}

@Composable
internal actual fun aiLauncher(): (() -> Unit)? = rememberSuperAppAiLauncher()

@Composable
internal actual fun SocialsBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
