package com.diegonmarcos.cloudc3.pages

/**
 * The live half of the Infra pages: what c3-infra-api can say that the declaration cannot (a disk's usage, this month's
 * cost, the zone's records as the API sees them). Every method returns the API's body or a NAMED failure; the page
 * keeps showing the declared value when one fails, and says why.
 */
interface FleetLive {
    /** GET [path] with the Authelia bearer this device already holds. */
    suspend fun get(path: String): Result

    /** This phone's own app-data volume, "X GB free of Y GB"; null if the OS cannot say. */
    fun thisPhoneStorage(): String?

    sealed class Result {
        data class Body(val text: String, val via: String = "") : Result()
        data class Failed(val why: String) : Result()
    }
}
