package com.diegonmarcos.superapp.modelcatalogue

import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/*
 * #2367 the Android twins of what src/commonMain names (same package and signature in src/wasmJsMain): the JVM's own number and date
 * texts, byte for byte what the lib printed before. No Android import: Cloud Code's Cordova build compiles this directory too.
 */
internal fun platformFixed2(x: Double): String = String.format(Locale.ROOT, "%.2f", x)

internal fun platformThreeFigures(x: Double): String = BigDecimal(x).round(MathContext(3)).stripTrailingZeros().toPlainString()

internal fun platformUtcDay(atMs: Long): String = Instant.ofEpochMilli(atMs).atZone(ZoneOffset.UTC).toLocalDate().toString()
