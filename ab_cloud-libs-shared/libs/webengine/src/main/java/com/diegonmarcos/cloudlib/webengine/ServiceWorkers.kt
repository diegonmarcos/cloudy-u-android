package com.diegonmarcos.cloudlib.webengine

import android.webkit.ServiceWorkerController
import android.webkit.WebSettings
import androidx.webkit.ProfileStore

/** #2359 the service-worker controller of a profile (the web apps' offline copies are service-worker caches). */
object ServiceWorkers {
    fun configure(profile: String? = null) {
        runCatching {
            val controller = if (profile != null && NamedProfiles.supported())
                ProfileStore.getInstance().getOrCreateProfile(profile).serviceWorkerController
            else ServiceWorkerController.getInstance()
            controller.serviceWorkerWebSettings.cacheMode = WebSettings.LOAD_DEFAULT
            controller.serviceWorkerWebSettings.blockNetworkLoads = false
        }
    }
}
