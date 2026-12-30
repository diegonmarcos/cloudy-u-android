package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONObject
import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #2490 Decl and SovCurvesStore moved to commonMain: every baked value still reaches both targets, and they read it as before. */
class DeclPortParityTest {
    private fun source(path: String): String = listOf(path, "app/$path").map { File(it) }.first { it.isFile }.readText()

    @Test
    fun bakedTextDecodesAsItDidOnAndroid() {
        val ui = JSONObject(DataFiles.buildJson).getJSONObject("ui")
        for (text in listOf(ui.getJSONArray("sections").toString(), ui.getJSONObject("stacks").toString(), "PM \u00B7 Equity \u20AC", "")) {
            val b64 = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
            assertEquals(text, Decl.decode(b64))
            // android.util.Base64 skipped line breaks and accepted a missing padding
            assertEquals(text, Decl.decode(b64.chunked(16).joinToString("\n").trimEnd('=')))
        }
    }

    @Test
    fun everyBakedDeclarationReachesBothTargets() {
        val script = source("build.gradle")
        val baked = Regex("""buildConfigField "String", "(UI_\w+|FLEET_MESH_B64|GIT_SHORT_SHA)"""").findAll(script).map { it.groupValues[1] }.toSet()
        val android = source("src/androidMain/kotlin/com/diegonmarcos/capitalfinterm/FinPlatform.kt")
        assertEquals(baked, Regex("""BuildConfig\.(\w+)""").findAll(android).map { it.groupValues[1] }.toSet())
        val fields = FinBaked::class.java.declaredFields.map { it.name }.filter { !it.startsWith("$") }.toSet()
        for (file in listOf("androidMain", "wasmJsMain")) {
            val body = source("src/$file/kotlin/com/diegonmarcos/capitalfinterm/FinPlatform.kt").substringAfter("actual fun platformBaked()")
            assertEquals(file, fields, Regex("""(?m)^\s+(\w+) = """).findAll(body).map { it.groupValues[1] }.toSet())
        }
        assertEquals(baked.size, fields.size)
    }

    @Test
    fun answersOfTheLiveSourcesMergeFieldByField() {
        val p = SovPoint(1.5, "2026-12-01", "s")
        val m = SovMeta("s", "n", "l", "f", false, emptyList())
        val a = SovCurves("", "g1", listOf("2Y", "10Y"), mapOf("US" to mapOf("2Y" to p)), mapOf("XX" to "why"), mapOf("US" to m))
        val b = SovCurves("a2", "g2", listOf("10Y", "30Y"), mapOf("DE" to mapOf("10Y" to p)), mapOf("YY" to "no"), mapOf("DE" to m))
        assertNull(SovCurvesStore.merge(emptyList()))
        assertEquals(a, SovCurvesStore.merge(listOf(a)))
        assertEquals(
            SovCurves("a2", "g1", listOf("2Y", "10Y", "30Y"), a.curves + b.curves, a.unavailable + b.unavailable, a.meta + b.meta),
            SovCurvesStore.merge(listOf(a, b)),
        )
    }
}
