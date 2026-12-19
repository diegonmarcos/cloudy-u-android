package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2207 stage B: every document Declarations reads comes by name from the platform source and is the same text the BuildConfig blob decodes to. */
class C3DocParityTest {
    private val plain = setOf(C3Doc.UI_BOTTOM_NAV, C3Doc.UI_DEFAULT_SECTION, C3Doc.UI_ICON_DEFAULT, C3Doc.C3_OPS_BASE_URL, C3Doc.C3_OPS_MESH_URLS)

    @Test
    fun `every document is served and each JSON document parses`() {
        for (d in C3Doc.values()) {
            val t = C3Data.document(d)
            if (d in plain) continue
            assertTrue("$d is empty", t.isNotBlank())
            assertNotNull("$d is not JSON", Declarations.element(t))
        }
    }

    @Test
    fun `Declarations reads the same values as the BuildConfig fields`() {
        assertEquals(BuildConfig.UI_DEFAULT_SECTION, C3Data.document(C3Doc.UI_DEFAULT_SECTION))
        assertEquals(BuildConfig.UI_BOTTOM_NAV, C3Data.document(C3Doc.UI_BOTTOM_NAV))
        assertEquals(BuildConfig.C3_OPS_BASE_URL, Declarations.opsBaseUrl)
        assertEquals(Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64), C3Data.document(C3Doc.UI_SECTIONS))
        assertEquals(Declarations.tabs.map { it.id }, Declarations.nav.bottomSections().map { it.id })
        assertTrue(Declarations.tabs.isNotEmpty())
        assertEquals(BuildConfig.UI_BOTTOM_NAV.isNotBlank(), Declarations.tabs.isNotEmpty())
    }
}
