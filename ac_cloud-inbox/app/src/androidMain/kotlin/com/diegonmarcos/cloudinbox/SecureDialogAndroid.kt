package com.diegonmarcos.cloudinbox

import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/** FLAG_SECURE on the dialog's own window; the activity's flag would not reach it. */
internal actual fun secureDialog(): DialogProperties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
