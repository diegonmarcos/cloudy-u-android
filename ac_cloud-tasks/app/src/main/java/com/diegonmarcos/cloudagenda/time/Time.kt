package com.diegonmarcos.cloudagenda.time

/** The dates of the shared code. The APK's twin is java.time itself, so every screen and test keeps its types; the browser's is src/wasmJsMain. */
typealias LocalDate = java.time.LocalDate
typealias YearMonth = java.time.YearMonth

fun nowMillis(): Long = System.currentTimeMillis()
