package com.diegonmarcos.superapp.profile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudlib.auth.ProviderStatus
import com.diegonmarcos.cloudlib.auth.SignIn
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2153 Cloud Me > Profile > Connect: the LIVE side of the sign-in providers (Cloudflare One, Cloud-Authelia, Google, GitHub) for the one provider list the host draws
 * (ac_cloud-me ProfileTabs: a status dot, the IDs, one action, a chevron per provider). This file measures; it draws nothing. Each family's state is the real result of its
 * last measurement: a probe of its declared `probe_url`, a bearer or a recorded sign-in identity on this phone, whether a VPN transport is active.
 */
class LiveProviders(val rows: Map<String, ProviderStatus.Row>, val log: AuthProviderLog) {
    /** Every ID the provider [family] proved on this phone (Google: several mails, Authelia: several users). */
    fun ids(family: String): List<String> = log.ids(family)
}

private tailrec fun Context.activityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activityOrNull()
    else -> null
}

private fun vpnOn(ctx: Context): Boolean = runCatching {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

/** Opens [url] in the browser; false when nothing on the phone can show it. */
fun openInBrowser(ctx: Context, url: String): Boolean = runCatching {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    val a = ctx.activityOrNull()
    if (a != null) a.startActivity(i) else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

/** The browser sign-in of [family] (Google, GitHub, Cloudflare One): its declared start (or login) URL; a sentence saying what happened, "" when the family has no browser sign-in. */
fun startBrowserSignIn(ctx: Context, family: String, row: ProviderStatus.Row?): String {
    val first = row?.ways?.firstOrNull() ?: return ""
    if (family != "google" && family != "github" && family != "cloudflare") return ""
    val url = first.startUrl.ifBlank { first.loginUrl }
    if (url.isBlank()) return "no sign-in page is declared for ${row.label}"
    return if (openInBrowser(ctx, url)) "${row.label} sign-in opened in the browser; finish there, then Re-check." else "no browser can open the sign-in page"
}

/** Blocking (IO): measures every family once, with no composition (the IPC route and the composable share it). */
fun measureProviders(ctx: Context): LiveProviders {
    val providers = SignIn.providers
    val families = ProviderStatus.families(providers)
    val log = AuthProviderLog(ctx)
    // one probe per family, side by side: the slowest sets the time, not the sum
    val pool = java.util.concurrent.Executors.newFixedThreadPool(families.size.coerceIn(1, 6))
    val probes = try {
        families.entries.map { (f, ways) -> f to pool.submit(java.util.concurrent.Callable { ProviderStatus.probe(ways.first().probeUrl) }) }.associate { (f, fut) -> f to runCatching { fut.get() }.getOrDefault(ProviderStatus.Probe(false)) }
    } finally { pool.shutdown() }
    val signals = ProviderStatus.Signals(
        autheliaBearer = runCatching { ConfigsPrefs(ctx).autheliaToken.isNotBlank() }.getOrDefault(false),
        signedIn = log.all(families.keys), probes = probes, vpnActive = vpnOn(ctx),
    )
    return LiveProviders(ProviderStatus.rows(providers, signals).associateBy { it.family }, log)
}

/** Measures the providers of Providers.kt that have a live probe; [tick] re-measures. Null until the first measurement lands. */
@Composable
fun rememberLiveProviders(tick: Int): LiveProviders? {
    val ctx = LocalContext.current
    var live by remember { mutableStateOf<LiveProviders?>(null) }
    LaunchedEffect(tick) { live = withContext(Dispatchers.IO) { runCatching { measureProviders(ctx) }.getOrNull() } }
    return live
}
