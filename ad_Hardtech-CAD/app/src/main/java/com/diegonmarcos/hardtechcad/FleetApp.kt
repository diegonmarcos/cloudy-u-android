package com.diegonmarcos.hardtechcad

import android.app.Application
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot

/** The fleet transport of this app, so libs:core's log and crash upload reaches c3-infra-api with the fleet bearer on the public path (else 401). */
class FleetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        runCatching { FleetBoot.start(this) }
    }
}
