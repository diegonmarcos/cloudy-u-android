package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable

/** What the Draw menu asks of the host: open a picture, export the PNG, choose the export folder, share. */
class DrawFiles(val open: () -> Unit, val export: () -> Unit, val folder: () -> Unit, val share: () -> Unit)

@Composable
expect fun rememberDrawFiles(ctl: DrawController): DrawFiles
