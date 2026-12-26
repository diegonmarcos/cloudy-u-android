package com.diegonmarcos.cloudlib.webengine

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.diegonmarcos.cloudlib.web.CloudWeb

/**
 * #2359 the fleet's web apps (the published Kotlin/Wasm builds and the WebApps grid that lists them) run and keep their files in the
 * host's own web view. They never open in another app, and a link leaving them goes to Cloud Browser, never to any other phone browser.
 */
object WebAppPolicy {
    const val ORIGIN = "https://diegonmarcos.github.io"
    const val APPS_BASE = "$ORIGIN/cloud-web/apps/"
    const val LISTING_BASE = "$ORIGIN/cloud-webapps/"

    enum class Route { HOST, CLOUD_BROWSER }

    /** The ONE profile rule: the view that shows a web app and the view that measures it ([WebAppsRuntime.PROFILE]) must agree. */
    fun profileFor(url: String?): String? = NamedProfiles.WEBAPPS.takeIf { isWebApp(url) }

    fun isWebApp(url: String?): Boolean = url != null && (url.startsWith(APPS_BASE) || url.startsWith(LISTING_BASE))

    fun slugOf(url: String): String? =
        url.takeIf { it.startsWith(APPS_BASE) }?.removePrefix(APPS_BASE)?.substringBefore('/')?.substringBefore('?')?.ifBlank { null }

    /** Where a navigation from [current] to [target] goes; null when [current] is not a web app (the host keeps its own rules). */
    fun route(current: String?, target: String): Route? = when {
        isWebApp(target) -> Route.HOST
        isWebApp(current) -> Route.CLOUD_BROWSER
        else -> null
    }

    /** The ONE intent a link leaving a web app may produce: package-pinned to Cloud Browser. */
    fun cloudBrowserIntent(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .setPackage(CloudWeb.CLOUD_BROWSER_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** False when Cloud Browser is absent: the caller then keeps the link inside itself. Never an unpinned VIEW. */
    fun openInCloudBrowser(ctx: Context, url: String): Boolean =
        runCatching { ctx.startActivity(cloudBrowserIntent(url)); true }.getOrDefault(false)
}
