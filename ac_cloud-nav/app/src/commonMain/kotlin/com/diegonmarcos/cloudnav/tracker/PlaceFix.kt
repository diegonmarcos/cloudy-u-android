package com.diegonmarcos.cloudnav.tracker

/** A position sample for the day cards. */
data class PlaceFix(val ts: Long, val lat: Double, val lon: Double, val predicted: Boolean = false, val accuracyM: Double = 0.0,
                    /** Where the fix came from: gps, net, cell, fused ("" = not recorded). */ val source: String = "")
