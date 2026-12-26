package com.diegonmarcos.cloudme

import androidx.compose.runtime.staticCompositionLocalOf

/** Resolves a tile/link target the way the shell's onTarget does; provided by the shell to every page. */
val LocalMeTarget = staticCompositionLocalOf<(String) -> Unit> { {} }
