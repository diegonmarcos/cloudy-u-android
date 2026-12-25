package com.diegonmarcos.fleet.platform

import kotlin.js.JsString
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val OWN = "https://cloud-vault.diegonmarcos.com"

@JsFun("() => indexedDB.databases().then(all => all.map(d => d.name).join(','))")
private external fun jsSecretsDbs(): Promise<JsString>

/** #2361 the real browser implementations in headless Chrome: IndexedDB + WebCrypto secrets, the private file system, localStorage. */
class WebStoresTest {
    @Test fun secretsSurviveAReload() = runTest {
        assertTrue(WebSecrets.load(OWN))
        val store = WebSecrets.store("t.secure")
        store.putString("k", "first")
        store.putString("k", "kept")
        WebSecrets.flush()
        assertTrue(WebSecrets.load(OWN))
        assertEquals("kept", WebSecrets.store("t.secure").getString("k"))
        assertEquals(setOf("k"), WebSecrets.store("t.secure").keys())
        WebSecrets.store("t.secure").remove("k")
        WebSecrets.flush()
        assertTrue(WebSecrets.load(OWN))
        assertNull(WebSecrets.store("t.secure").getString("k"))
    }

    @Test fun theSharedOriginNeverWritesTheDatabaseAndWipesIt() = runTest {
        assertTrue(WebSecrets.load(OWN))
        WebSecrets.store("t.secure").putString("old", "persisted before")
        WebSecrets.flush()
        assertTrue(hasSecretsDb())
        assertFalse(WebSecrets.load("https://diegonmarcos.github.io"))
        assertFalse(hasSecretsDb())
        val store = WebSecrets.store("t.secure")
        assertNull(store.getString("old"))
        store.putString("k", "session only")
        WebSecrets.flush()
        assertEquals("session only", store.getString("k"))
        assertFalse(hasSecretsDb())
        store.remove("k")
        // the test runner's own origin is not declared either: the default argument reads it
        assertFalse(WebSecrets.load())
    }

    private suspend fun hasSecretsDb(): Boolean = jsSecretsDbs().await<JsString>().toString().split(",").contains("fleet-secrets")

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
