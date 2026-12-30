package com.diegonmarcos.cloudcanvas.board

import com.diegonmarcos.cloudcanvas.store.DirFiles
import java.io.File

/** The boards in a directory of app storage. */
fun BoardStore(dir: File): BoardStore = BoardStore(DirFiles(dir))
