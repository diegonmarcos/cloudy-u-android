package com.diegonmarcos.cloudsuperintel.ui

import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** A shared string outside a composition (a toast, a callback): the APK reads it from its own assets. */
internal fun uiString(res: StringResource, vararg args: Any): String = runBlocking { getString(res, *args) }
