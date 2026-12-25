package com.diegonmarcos.superapp.modelcataloguepage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** #2367 a browser has one thread and no blocking I/O: the page's IO dispatcher is Default there. */
internal val Dispatchers.IO: CoroutineDispatcher get() = Dispatchers.Default
