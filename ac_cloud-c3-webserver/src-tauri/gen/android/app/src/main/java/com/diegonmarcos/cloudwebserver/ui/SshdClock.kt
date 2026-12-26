package com.diegonmarcos.cloudwebserver.ui

/** A check's time of day in the phone's zone: the Android twin of the commonMain rows. */
internal fun clock(ms: Long): String = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))
