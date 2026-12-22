package com.diegonmarcos.superapp.fleetconfigs

/** #2216 the field a thread other than the writer reads: the JVM's @Volatile (the shared sources name it PlatformVolatile; the browser twin is a marker). */
internal typealias PlatformVolatile = Volatile
