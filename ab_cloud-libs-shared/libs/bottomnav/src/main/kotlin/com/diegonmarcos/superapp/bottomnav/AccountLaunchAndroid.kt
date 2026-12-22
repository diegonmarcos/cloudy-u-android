package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable

/** #2216 the Android side of the Profile twin (rememberAccountLauncher, commonMain): the credential Profile read from Cloud Account (AppProfileView). */
@Composable
internal fun platformAppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    AppProfileDialog(onClose, onOpenAccount)
}
