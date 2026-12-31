package com.diegonmarcos.cloudc3.cloud

import java.util.ServiceLoader

/**
 * #2503 the Android source of [C3Data]: the one [C3DataSource] the host app declares in META-INF/services (a service file, so the JVM suites and
 * every process find it with no Application hook). No declaration or two of them is a build mistake and says so.
 */
fun platformDataSource(): C3DataSource =
    ServiceLoader.load(C3DataSource::class.java, C3DataSource::class.java.classLoader).toList().let { found ->
        found.singleOrNull() ?: error("libs:c3-stores: the app must declare exactly one ${C3DataSource::class.java.name} in META-INF/services, found ${found.size}")
    }
