package com.diegonmarcos.fleet.platform

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #2361 the real browser implementations in headless Chrome: IndexedDB + WebCrypto secrets, the private file system, localStorage. */
class WebStoresTest {
    @Test fun secretsSurviveAReload() = runTest {
        assertTrue(WebSecrets.load())
        val store = WebSecrets.store("t.secure")
        store.putString("k", "first")
        store.putString("k", "kept")
        WebSecrets.flush()
        assertTrue(WebSecrets.load())
        assertEquals("kept", WebSecrets.store("t.secure").getString("k"))
        assertEquals(setOf("k"), WebSecrets.store("t.secure").keys())
        WebSecrets.store("t.secure").remove("k")
        WebSecrets.flush()
        assertTrue(WebSecrets.load())
        assertNull(WebSecrets.store("t.secure").getString("k"))
    }

    @Test fun filesAndKeyValuesArePersisted() = runTest {
        val p = WasmAppPlatform(MapDocs(emptyMap()))
        p.files.writeText("t2360/a.txt", "hello")
        assertEquals("hello", p.files.readText("t2360/a.txt"))
        assertTrue(p.files.delete("t2360/a.txt"))
        assertNull(p.files.read("t2360/a.txt"))
        p.kv("t2360").putString("k", "v")
        assertEquals("v", WasmAppPlatform(MapDocs(emptyMap())).kv("t2360").getString("k"))
        p.kv("t2360").remove("k")
    }

    @Test fun resourcesByName() {
        WasmFleetResources.strings = mapOf("title" to "T")
        WasmFleetResources.colors = mapOf("app_accent" to 0xFF112233L)
        assertEquals("T", WasmFleetResources.string("title"))
        assertEquals(androidx.compose.ui.graphics.Color(0xFF112233), WasmFleetResources.color("app_accent"))
        assertNull(WasmFleetResources.color("nope"))
    }
}
