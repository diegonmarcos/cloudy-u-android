package com.diegonmarcos.superapp.bottomnav

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable

/** #2216 the Android side of the Profile twin (rememberAccountLauncher, commonMain): the credential Profile read from Cloud Account (AppProfileView). */
@Composable
internal fun platformAppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    AppProfileDialog(onClose, onOpenAccount)
}

/** #2326 the same Profile as a page of the app's navigation: no Close (Back and the bottom nav leave it). */
@Composable
internal fun platformAppProfilePage(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    AppProfileView(onClose, onOpenAccount, hosted = true)
}

/** The installed app's own launcher icon (the top bar beside the breadcrumb, the dialog form's cover). */
@Composable
public fun ProfileAppIcon(modifier: Modifier = Modifier) {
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
