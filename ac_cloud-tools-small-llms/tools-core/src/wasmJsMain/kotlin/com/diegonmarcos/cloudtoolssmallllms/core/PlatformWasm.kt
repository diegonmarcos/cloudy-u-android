@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudtoolssmallllms.core

// #2353 the browser twins of PlatformJvm.kt; wasm-logic holds them to the JVM's answers.

/** A page has one thread. */
internal class PerThread<T : Any> {
    private var cell: T? = null
    fun get(): T? = cell
    fun set(value: T) { cell = value }
}

private fun jsFixed4(x: Double): String = js("x.toFixed(4)")

private fun jsThree(x: Double): String = js("x.toPrecision(3)")

/** A JavaScript number text ("1.20e-7") without an exponent and without trailing zeros. */
private fun plain(text: String): String {
    val sign = if (text.startsWith("-")) "-" else ""
    val body = text.removePrefix("-")
    val mantissa = body.substringBefore('e')
    val exponent = body.substringAfter('e', "0").toInt()
    val digits = mantissa.replace(".", "")
    val point = mantissa.substringBefore('.').length + exponent
    val all = when {
        point <= 0 -> "0." + "0".repeat(-point) + digits
        point >= digits.length -> digits + "0".repeat(point - digits.length)
        else -> digits.substring(0, point) + "." + digits.substring(point)
    }
    val cut = if ('.' in all) all.trimEnd('0').trimEnd('.') else all
    return if (cut == "0") cut else sign + cut
}

internal fun plainDecimal(v: Double): String = plain(v.toString().replace('E', 'e'))

internal fun fixed4(x: Double): String = jsFixed4(x)

internal fun threeFigures(x: Double): String = plain(jsThree(x))
