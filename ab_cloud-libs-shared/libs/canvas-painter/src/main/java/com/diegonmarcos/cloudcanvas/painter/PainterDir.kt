package com.diegonmarcos.cloudcanvas.painter

import com.diegonmarcos.cloudcanvas.store.DirFiles
import java.io.File

/** The painting in a directory of app storage. */
fun PainterStore(dir: File): PainterStore = PainterStore(DirFiles(dir))
