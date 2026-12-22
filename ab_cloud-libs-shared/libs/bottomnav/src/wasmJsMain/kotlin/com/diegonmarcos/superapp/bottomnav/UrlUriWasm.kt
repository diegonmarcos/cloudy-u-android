package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import com.diegonmarcos.fleet.shim.ShimHost
import kotlinx.browser.window

/*
 * #2216 the browser side of the Url-Uri platform twins declared by UrlUri.kt (commonMain). Back is the browser's Back (the page's BackHandlers run
 * first, as the system Back runs the Activity's); a page cannot be sent behind the launcher; force close closes the tab where the browser allows it;
 * restart reloads the page (a cold start of the same app). The host app's BuildConfig is the generated host's table.
 */

internal fun platformUrlUriBack(ctx: Context) { window.history.back() }

internal fun platformUrlUriToBackground(ctx: Context) {}

internal fun platformUrlUriForceClose(ctx: Context) { window.close() }

internal fun platformUrlUriRestart(ctx: Context) { window.location.reload() }

internal fun platformHostBuildConfigField(ctx: Context, name: String): String = ShimHost.buildConfig[name].orEmpty()
