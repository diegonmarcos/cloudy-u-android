package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable

/** What the Play transport asks of the host: render and save the WAV, choose the export folder. */
class PlayFiles(val export: () -> Unit, val folder: () -> Unit)

@Composable
expect fun rememberPlayFiles(ctl: PlayController): PlayFiles

/** True when a microphone take may start now; false after asking for the permission (the page says so). */
@Composable
expect fun rememberMicGate(ctl: PlayController): () -> Boolean
