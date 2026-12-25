package com.diegonmarcos.cloudsuperintel

import android.app.Application
import com.diegonmarcos.superapp.fleetendpoints.FleetTransport
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot

/**
 * #2103 P1b Cloud SI's process start: the fleet endpoints run here as in every app that is not Cloud Account (Cloud Vault, the SuperApp;
 * Cloud Account itself runs its own declaration through FleetEndpointsRuntime): [FleetBoot] pulls the pairs Cloud Account publishes
 * (grant fleet.endpoints), registers them on the shared transport and re-probes the mesh on every network change. The C3 Bot feed's own
 * pair is put there at once from the same catalogue, so the feed is mesh first before Account answers. Never fatal.
 */
class SiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { FleetBoot.start(this) }
        runCatching { val d = TopicsDecl.baked; FleetFeedPair.ensure(FleetTransport.router, BuildConfig.FEED_PUBLIC_URL, BuildConfig.FEED_MESH_URL, d.feedPath) }
        // #2103 P2 (the fallback of the push wake below) the C3 Bot feed is read in the background and new messages are notified with the app closed
        runCatching { TopicsReceiveWorker.schedule(this) }
        // #2336 the local ML libs this app owns are kept current
        runCatching { com.diegonmarcos.cloudsuperintel.specialists.MlUpdateWorker.schedule(this) }
        // #2092/#2103 the push wake over the fleet's own ntfy: held when the topic credential is delivered (read off the main thread)
        Thread({ runCatching { TopicsWakeService.startIfDelivered(this) } }, "si-wake-start").also { it.isDaemon = true }.start()
    }
}
