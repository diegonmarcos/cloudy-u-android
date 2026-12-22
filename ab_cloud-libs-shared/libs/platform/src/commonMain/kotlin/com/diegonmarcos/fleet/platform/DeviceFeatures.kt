package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 the device features a browser either reaches through its own API (media, location, user verification, notifications) or does not have at all.
 * [Availability.Unavailable] always carries the reason; a screen draws it with [KitUnavailable] (the one difference the parity guard allows, declared in
 * build.json::web.unavailable).
 */
sealed class Availability<out T> {
    data class Available<T>(val value: T) : Availability<T>()
    data class Unavailable(val reason: String) : Availability<Nothing>()
}

/** One still picture: JPEG bytes and its pixel size. */
class Capture(val jpeg: ByteArray, val width: Int, val height: Int)

interface MediaCapture {
    /** Asks for the camera and takes one still picture ([front] = the user-facing camera). */
    suspend fun still(front: Boolean = false): Availability<Capture>
}

data class GeoFix(val lat: Double, val lon: Double, val accuracyM: Double, val atMs: Long)

interface Geo {
    suspend fun current(): Availability<GeoFix>
}

interface Biometric {
    /** Asks the user to verify themselves on this device (fingerprint, face, PIN; the browser's platform authenticator). True when they did. */
    suspend fun verify(reason: String): Availability<Boolean>
}

interface Notifications {
    /** Shows one notification; Unavailable when the user has not allowed them. */
    suspend fun show(id: Int, title: String, text: String): Availability<Unit>
}

/**
 * The features that exist only on the phone. Android answers with the real API (through the app's own engine); a browser answers
 * [Availability.Unavailable] with the reason. Declared once here so every app names the same set.
 */
enum class DeviceFeature(val reason: String) {
    BLUETOOTH("Bluetooth is a phone radio; a browser page cannot reach it"),
    USB("USB devices are reached by the phone's USB host"),
    NFC("NFC is a phone radio"),
    TELEPHONY("Calls and SMS are the phone's telephony"),
    IME("The keyboard is the phone's input method"),
    SHELL("A shell runs on the phone"),
    SHIZUKU("Shizuku grants are the phone's"),
    WIREGUARD("The WireGuard tunnel is the phone's VPN service"),
    PACKAGE_INSTALL("Installing apps is the phone's package installer"),
}

/** A device-only engine: [engine] is null on the browser, and [availability] names why. */
class DeviceOnly<T>(val feature: DeviceFeature, val engine: T?) {
    val availability: Availability<T> get() = engine?.let { Availability.Available(it) } ?: Availability.Unavailable(feature.reason)
}

/** Every device feature answers Unavailable with [reason]: the fixture platform's. */
class NoDevice(private val reason: String) : MediaCapture, Geo, Biometric, Notifications {
    override suspend fun still(front: Boolean): Availability<Capture> = Availability.Unavailable(reason)
    override suspend fun current(): Availability<GeoFix> = Availability.Unavailable(reason)
    override suspend fun verify(reason: String): Availability<Boolean> = Availability.Unavailable(this.reason)
    override suspend fun show(id: Int, title: String, text: String): Availability<Unit> = Availability.Unavailable(reason)
}
