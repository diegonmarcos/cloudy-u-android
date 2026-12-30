package com.diegonmarcos.clouddrive

import android.app.Application
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot

/**
 * The fleet transport of this app: the endpoint pairs and the bearer Cloud Account publishes, behind `FleetHttpSeam`, so libs:core's
 * log and crash upload reaches c3-infra-api on the mesh, or on the public path WITH the fleet bearer. Without it that upload is a
 * plain request and the public path answers 401.
 */
class DriveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FleetBoot.start(this)
    }
}
