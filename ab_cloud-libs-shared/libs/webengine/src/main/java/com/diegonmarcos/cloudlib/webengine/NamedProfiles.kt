package com.diegonmarcos.cloudlib.webengine

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * #2359 named WebView profiles (own cookies, storage, caches, service workers) inside the HOST app's `app_webview` directory. A WebView
 * provider without profiles leaves everything in the app's default directory.
 */
object NamedProfiles {
    /** The SuperApp's web apps: their files stay under the SuperApp. */
    const val WEBAPPS = "webapps"

    fun supported(): Boolean = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)

    /** MUST run before [wv] loads anything. A null [name] leaves the default profile. */
    fun bind(wv: WebView, name: String?) {
        name ?: return
        runCatching {
            ProfileStore.getInstance().getOrCreateProfile(name)
            WebViewCompat.setProfile(wv, name)
        }
    }

    fun cookies(name: String): CookieManager = ProfileStore.getInstance().getOrCreateProfile(name).cookieManager
}
