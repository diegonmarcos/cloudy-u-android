package com.diegonmarcos.cloudinbox

import androidx.compose.runtime.Composable

/** A browser takes no such hint, and the web build takes no key: it neither reads nor writes encrypted rooms. */
@Composable
internal actual fun Unlearned(content: @Composable () -> Unit) = content()
