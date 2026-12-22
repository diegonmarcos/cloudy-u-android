package com.diegonmarcos.superapp.fleetconfigs

/** #2216 a browser page has one thread: a field needs no memory barrier, so the shared sources' @PlatformVolatile is a marker here. */
@Target(AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
internal annotation class PlatformVolatile
