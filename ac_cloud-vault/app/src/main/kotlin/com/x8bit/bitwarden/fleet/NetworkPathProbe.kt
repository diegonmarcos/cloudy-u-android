package com.x8bit.bitwarden.fleet

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/** #2095 Decides mesh versus public from the device's own addresses (10.0.0.0/24, fd0c:1d00::/32). */
object NetworkPathProbe {
    fun classify(addresses: List<InetAddress>): NetworkPath =
        if (addresses.any(::isMeshAddress)) NetworkPath.MESH else NetworkPath.PUBLIC

    fun isMeshAddress(address: InetAddress): Boolean {
        val b = address.address.map { it.toInt() and 0xFF }
        return when (address) {
            is Inet4Address -> b[0] == 10 && b[1] == 0 && b[2] == 0
            is Inet6Address -> b[0] == 0xFD && b[1] == 0x0C && b[2] == 0x1D && b[3] == 0x00
            else -> false
        }
    }

    /** Reads this device's interface addresses; an unreadable interface list counts as public. */
    @Suppress("TooGenericExceptionCaught")
    fun current(): NetworkPath = try {
        classify(
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .flatMap { it.inetAddresses.toList() },
        )
    } catch (e: Exception) {
        NetworkPath.PUBLIC
    }
}
