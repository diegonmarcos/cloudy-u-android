package com.diegonmarcos.cloudbrowser.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * #2039 (audit #2029 B3) the network rule of the pinned-site copy in Cloud Browser.
 *
 * A pinned site answers what its copy holds from the copy. What the copy does not hold is loaded by the WebView and then,
 * off the request path, fetched a SECOND time by the background recorder to store it. On a metered network that second
 * fetch doubles the bytes of every page of a pinned site, so there the copy only answers what it already holds and records
 * nothing: the WebView loads the rest once, as for any other site. Full-site downloads keep their own rule (a tap runs now;
 * unattended waits for the charger and unmetered Wi-Fi).
 */
object PinNetRule {
    /**
     * Pure. True when the request is handed to the pinned copy (serve it, or serve it and record it); false when the WebView
     * loads it alone and nothing is recorded. [metered] = the active network is not unmetered; [stored] = the copy holds
     * this exact address.
     */
    fun handToCopy(metered: Boolean, stored: Boolean): Boolean = !metered || stored

    /** Pure. Only a network that is up, has internet and is NOT_METERED (and not reported metered) counts as unmetered; a doubt is metered. */
    fun metered(hasNetwork: Boolean, notMetered: Boolean, activeMetered: Boolean): Boolean = !(hasNetwork && notMetered && !activeMetered)

    /** The phone's active network right now; anything that cannot be read is metered (fail closed). */
    fun metered(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        metered(
            hasNetwork = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            notMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true,
            activeMetered = cm.isActiveNetworkMetered,
        )
    }.getOrDefault(true)
}
