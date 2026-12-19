package com.diegonmarcos.superapp.bottomnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2207 TopBarDecl moved to commonMain (the wasm page reads the same declaration): every field it parsed in src/main it still parses, and the rules of [TopBarDecl.problems] are unchanged. */
class TopBarDeclTest {
    @Test
    fun `every declared field is read`() {
        val d = TopBarDecl.parse("""{"drawer":true,"ai":true,"settings":["account","configs"],"inline_actions":true}""")!!
        assertTrue(d.drawer); assertTrue(d.ai); assertTrue(d.inlineActions)
        assertEquals(listOf("account", "configs"), d.settings)
        assertTrue(d.problems().isEmpty())
    }

    @Test
    fun `an empty, unknown or repeated declaration is a problem and a non-object is no bar`() {
        assertTrue(TopBarDecl().problems().isNotEmpty())
        assertTrue(TopBarDecl(settings = listOf("bogus")).problems().isNotEmpty())
        assertTrue(TopBarDecl(drawer = true, settings = listOf("account", "account")).problems().isNotEmpty())
        assertNull(TopBarDecl.parse("[1]"))
        assertNull(TopBarDecl.fromBuildConfig(""))
    }

    @Test
    fun `the BuildConfig form decodes base64 with or without padding`() {
        val json = """{"drawer":true}"""
        val b64 = java.util.Base64.getEncoder().encodeToString(json.toByteArray())
        assertTrue(TopBarDecl.fromBuildConfig(b64)!!.drawer)
        assertTrue(TopBarDecl.fromBuildConfig(b64.trimEnd('='))!!.drawer)
    }
}
