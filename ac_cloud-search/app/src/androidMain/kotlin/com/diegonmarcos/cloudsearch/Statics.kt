package com.diegonmarcos.cloudsearch

import android.util.Base64

private fun decoded(b64: String) = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)

actual fun samplePagesDocument(): String = decoded(BuildConfig.SAMPLE_PAGES_B64)
actual fun fleetAppsDocument(): String = decoded(BuildConfig.FLEET_APPS_B64)
actual val GIT_SHORT_SHA: String get() = BuildConfig.GIT_SHORT_SHA
