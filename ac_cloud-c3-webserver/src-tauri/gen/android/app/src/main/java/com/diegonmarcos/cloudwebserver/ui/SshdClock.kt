package com.diegonmarcos.cloudwebserver.ui

import com.diegonmarcos.cloudwebserver.formatTime

/** A check's time of day in the device's zone. */
internal fun clock(ms: Long): String = formatTime("HH:mm:ss", ms)
