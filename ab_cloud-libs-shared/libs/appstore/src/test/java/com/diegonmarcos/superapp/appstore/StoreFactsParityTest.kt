package com.diegonmarcos.superapp.appstore

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 field parity: the shared detail page shows every value the fleet manifest holds for an app, and every Store row has one shelf. */
class StoreFactsParityTest {
    private val file = listOf("aa_cloud-superapp/data", "../aa_cloud-superapp/data", "../../../aa_cloud-superapp/data")
        .map { File(it, "constellation-fleet.json") }.first { it.exists() }
    private val manifest = FleetManifest.parse(file.readText())!!

    private fun values(v: Any?): List<String> = when (v) {
        is JSONObject -> v.keys().asSequence().flatMap { values(v.get(it)) }.toList()
        is JSONArray -> (0 until v.length()).flatMap { values(v.get(it)) }
        is String -> listOf(v)
        is Number -> listOf(v.toString())
        else -> emptyList()
    }

    @Test fun detailShowsEveryManifestValue() {
        val apps = JSONObject(file.readText()).getJSONArray("apps")
        for (i in 0 until apps.length()) {
            val raw = apps.getJSONObject(i)
            val shown = StoreFacts.detail(manifest.app(raw.getString("id"))!!).joinToString("\n") { it.second }
            for (key in raw.keys()) for (v in values(raw.get(key))) assertTrue("${raw.getString("id")} $key: $v", v in shown)
        }
    }

    @Test fun everyStoreRowIsOnItsGroupPageOnce() {
        for (g in manifest.storeGroups) {
            val expected = g.members.filter { manifest.app(it) != null }.sorted()
            assertTrue(g.id, shelved(manifest, g).flatMap { s -> s.second.map { it.id } }.sorted() == expected)
        }
    }

    @Test fun declaredWebAddressesFindTheirApp() {
        val urls = StoreFacts.webUrls("""{"wasm":[{"path":"ac_cloud-calc","urls":["diegonmarcos.github.io/cloud-web/apps/cloud-calc/"]},{"path":"ac_cloud-nav","urls":[]}]}""")
        assertTrue(StoreFacts.webUrlOf(manifest.app("calc")!!, urls) == "https://diegonmarcos.github.io/cloud-web/apps/cloud-calc/")
        assertTrue(StoreFacts.webUrlOf(manifest.app("nav")!!, urls).isEmpty())
    }
}
