package com.diegonmarcos.cloudcalc.sound

import com.diegonmarcos.cloudlib.cymatics.Cymatics

/** The plate mode (n, m) of every partial, strongest first. */
fun CymaticsMap.Drive.modes(): List<Pair<Int, Int>> = partials.map { Cymatics.modeOf(it.first) }

/** [CymaticsMap.field] over the shared plate of libs:cymatics. */
fun CymaticsMap.field(drive: CymaticsMap.Drive, size: Int): FloatArray = field(drive, size, Cymatics::blend)
