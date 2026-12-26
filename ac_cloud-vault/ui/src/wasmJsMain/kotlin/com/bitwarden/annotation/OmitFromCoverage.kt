package com.bitwarden.annotation

/** Web twin of the :annotation module's marker (the generated web root compiles no :annotation module). */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FILE, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class OmitFromCoverage
