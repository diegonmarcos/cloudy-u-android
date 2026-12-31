package com.diegonmarcos.cloudinbox

import androidx.compose.ui.window.DialogProperties

/** A browser has no screenshot flag, and the web build shows no key: it neither reads nor writes encrypted rooms. */
internal actual fun secureDialog(): DialogProperties = DialogProperties()
