package com.diegonmarcos.cloudsearch

import com.diegonmarcos.fleet.platform.FleetPlatform

/** The declarations app/build.gradle baked into the page: the values the APK reads from BuildConfig. */
internal fun webDoc(name: String): String = FleetPlatform.current.docs.require(name)

actual fun samplePagesDocument(): String = webDoc("samples")
actual fun fleetAppsDocument(): String = webDoc("fleet_apps")
actual val GIT_SHORT_SHA: String get() = webDoc("git_sha")
