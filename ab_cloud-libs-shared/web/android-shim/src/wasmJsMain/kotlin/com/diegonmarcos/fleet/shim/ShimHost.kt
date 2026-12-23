package com.diegonmarcos.fleet.shim

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * #2216 S3 what the generated host wires once: the toasts the shimmed android.widget.Toast posts (drawn by the host's snackbar), the documents of the
 * app (assets, as the APK packs them), and the browser's log sink.
 */
object ShimHost {
    private val toasts = Channel<String>(Channel.BUFFERED)
    val toastFlow: Flow<String> get() = toasts.receiveAsFlow()
    fun toast(text: String) { toasts.trySend(text) }

    /** The app's assets (debug + main source sets, as the published debug APK packs them), path -> bytes; preloaded by the host. */
    val assets = HashMap<String, ByteArray>()

    /**
     * The host app's BuildConfig String fields by name, installed by the generated host: what Android code reads of the HOST app's BuildConfig by
     * reflection (`Class.forName("<pkg>.BuildConfig")`, e.g. libs:bottomnav's UrlUriBuildConfig) its browser twin reads here.
     */
    val buildConfig = HashMap<String, String>()

    /** The app's label, as the APK's manifest declares it (application android:label, resolved from res/): what the launcher and the title show. */
    var appLabel: String = ""
}
