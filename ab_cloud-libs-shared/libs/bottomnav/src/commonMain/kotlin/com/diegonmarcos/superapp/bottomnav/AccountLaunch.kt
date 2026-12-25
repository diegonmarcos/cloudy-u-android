package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * How an app opens Cloud Account (ac_cloud-account, `extapp:cloud-account`): the same explicit
 * `com.diegonmarcos.cloudaccount.OPEN` intent SuperApp's Account entry sends (AccountHandoff) and the
 * browser sends. Kept here so the Settings dropdown's Account entry is ONE launch, not one per app.
 * A package-pinned intent: an app that is not installed is a false return, never a crash.
 */
public object AccountLaunch {
    public const val PKG: String = "com.diegonmarcos.cloudaccount"
    public const val ACTION_OPEN: String = "$PKG.OPEN"

    public fun intent(): Intent = Intent(ACTION_OPEN).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** #2159 the SuperApp serves the same OPEN door under its own name (it opens Setup > Apps > Account); asked first, [ACTION_OPEN] (Cloud Account) is the fallback. */
    public const val NEW_PKG: String = "com.diegonmarcos.superapp"
    public const val NEW_ACTION_OPEN: String = "$NEW_PKG.ACCOUNT_OPEN"
    public fun newIntent(): Intent = Intent(NEW_ACTION_OPEN).setPackage(NEW_PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens the account page: the SuperApp's door first, Cloud Account's as the fallback. False when neither is installed or will start. */
    public fun open(ctx: Context): Boolean = listOf(newIntent(), intent()).any { i -> runCatching { ctx.startActivity(i); true }.getOrDefault(false) }
}

/**
 * The Account action for [AppTopBarScaffold]: launches Cloud Account, and tells the user (a toast) when it
 * is not installed or will not start. [onMissing] replaces the toast (an app that offers the install).
 */
@Composable
public fun rememberAccountLauncher(onMissing: (() -> Unit)? = null): () -> Unit {
    val ctx = LocalContext.current
    val missing = stringResource(R.string.app_top_bar_account_missing)
    val fallback by rememberUpdatedState(onMissing)
    // #2140 the Profile entry shows the credential Profile in the app; #2326 as a page of the app: the scaffold handed this launcher draws it.
    val state = rememberSaveable { mutableStateOf(false) }
    val route = remember { ProfileRoute(state) }
    val openAccount = remember(ctx, missing) {
        {
            if (!AccountLaunch.open(ctx)) {
                val handler = fallback
                if (handler != null) handler() else Toast.makeText(ctx, missing, Toast.LENGTH_SHORT).show()
            }
        }
    }
    route.openAccount = openAccount
    val openProfile: () -> Unit = remember(route) { { route.open() } }
    DisposableEffect(openProfile) { ProfileRoutes.add(openProfile, route); onDispose { ProfileRoutes.remove(openProfile) } }
    // no scaffold took the route: the dialog form. Two frames first, so a restored open route is not flashed as a dialog before its host registers.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos { }; withFrameNanos { }; settled = true }
    if (settled && route.isOpen && !route.hosted) platformAppProfileDialog(onClose = { route.close() }, onOpenAccount = { route.close(); openAccount() })
    return openProfile
}
