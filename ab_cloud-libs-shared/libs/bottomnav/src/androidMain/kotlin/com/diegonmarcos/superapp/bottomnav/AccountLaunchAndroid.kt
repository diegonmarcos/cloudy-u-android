package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable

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

internal actual fun platformOpenAccount(ctx: NavContext): Boolean = AccountLaunch.open(ctx)

@Composable
internal actual fun platformAccountMissing(): String = stringResource(R.string.app_top_bar_account_missing)

internal actual fun platformNavToast(ctx: NavContext, text: String) {
    Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
}

/** #2216 the Android side of the Profile twin (rememberAccountLauncher, commonMain): the credential Profile read from Cloud Account (AppProfileView). */
@Composable
internal actual fun platformAppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    AppProfileDialog(onClose, onOpenAccount)
}

/** #2326 the same Profile as a page of the app's navigation: no Close (Back and the bottom nav leave it). */
@Composable
internal actual fun platformAppProfilePage(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    AppProfileView(onClose, onOpenAccount, hosted = true)
}

/** The installed app's own launcher icon (the top bar beside the breadcrumb, the dialog form's cover). */
@Composable
public actual fun ProfileAppIcon(modifier: Modifier) {
    val ctx = LocalContext.current
    val bitmap = remember(ctx) {
        runCatching {
            val d = ctx.packageManager.getApplicationIcon(ctx.packageName)
            android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                d.setBounds(0, 0, 96, 96)
                d.draw(android.graphics.Canvas(b))
            }.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = modifier)
}
