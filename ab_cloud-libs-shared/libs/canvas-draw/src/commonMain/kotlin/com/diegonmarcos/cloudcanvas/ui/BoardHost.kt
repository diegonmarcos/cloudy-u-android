package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable

/** What the Board page asks of the device: pictures in, PNGs out, and the clipboard. */
class BoardHost(
    /** Opens the picture picker; each chosen picture goes to the controller. */
    val pickImages: () -> Unit,
    /** Saves a PNG under [String] where the user keeps exports. */
    val savePng: (String, ByteArray) -> Unit,
    val copyPng: (ByteArray) -> Unit,
    val copyText: (String) -> Unit,
    /** Reads the clipboard: a picture goes to the controller, text to [String]'s taker. */
    val paste: (onText: (String) -> Unit) -> Unit,
)

@Composable
expect fun rememberBoardHost(ctl: BoardController): BoardHost
