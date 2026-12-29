package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * The Account action for [AppTopBarScaffold]: launches Cloud Account, and tells the user (a toast) when it
 * is not installed or will not start. [onMissing] replaces the toast (an app that offers the install).
 */
@Composable
public fun rememberAccountLauncher(onMissing: (() -> Unit)? = null): () -> Unit {
    val ctx = navContext()
    val missing = platformAccountMissing()
    val fallback by rememberUpdatedState(onMissing)
    // #2140 the Profile entry shows the credential Profile in the app; #2326 as a page of the app: the scaffold handed this launcher draws it.
    val state = rememberSaveable { mutableStateOf(false) }
    val route = remember { ProfileRoute(state) }
    val openAccount = remember(ctx, missing) {
        {
            if (!platformOpenAccount(ctx)) {
                val handler = fallback
                if (handler != null) handler() else platformNavToast(ctx, missing)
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
