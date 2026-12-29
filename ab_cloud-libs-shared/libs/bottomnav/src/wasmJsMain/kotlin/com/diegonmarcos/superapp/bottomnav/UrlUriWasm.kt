package com.diegonmarcos.superapp.bottomnav

import kotlinx.browser.window

/*
 * #2216 the browser side of the Url-Uri platform twins declared by UrlUri.kt (commonMain). Back is the browser's Back (the page's BackHandlers run
 * first, as the system Back runs the Activity's); a page cannot be sent behind the launcher; force close closes the tab where the browser allows it;
 * restart reloads the page (a cold start of the same app). The host app's BuildConfig is [pageBuildConfig].
 */

internal actual fun platformUrlUriBack(ctx: NavContext) { window.history.back() }

internal actual fun platformUrlUriToBackground(ctx: NavContext) {}

internal actual fun platformUrlUriForceClose(ctx: NavContext) { window.close() }

internal actual fun platformUrlUriRestart(ctx: NavContext) { window.location.reload() }

/** The host app's BuildConfig constants the page's main() fills in (a page has no class to read them from). */
public val pageBuildConfig: MutableMap<String, String> = mutableMapOf()

internal actual fun platformHostBuildConfigField(ctx: NavContext, name: String): String = pageBuildConfig[name].orEmpty()
