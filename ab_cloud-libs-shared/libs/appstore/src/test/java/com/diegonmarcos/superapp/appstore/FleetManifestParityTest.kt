package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.Fleet
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2490 the shared manifest reader answers what the phone's engine reader answers, on the committed fleet file, field by field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FleetManifestParityTest {
    private val file = listOf("aa_cloud-superapp/data", "../aa_cloud-superapp/data", "../../../aa_cloud-superapp/data")
        .map { File(it, "constellation-fleet.json") }.first { it.exists() }
    private val b64 = android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.DEFAULT)
    private val manifest = FleetManifest.parse(file.readText())!!

    @Test fun everyAppFieldMatchesTheEngineReader() {
        val engine = Fleet.parse(b64)
        assertTrue(engine.size > 40)
        assertEquals(engine.map { it.id }, manifest.apps.map { it.id })
        for ((e, m) in engine.zip(manifest.apps)) {
            assertEquals(e.id, e.label, m.label)
            assertEquals(e.id, e.pkg, m.pkg)
            assertEquals(e.id, e.altId?.takeIf { it != "null" }, m.altId)
            assertEquals(e.id, listOf(e.registry, e.namespace, e.image, e.tag, e.asset), listOf(m.registry, m.namespace, m.image, m.tag, m.asset))
            assertEquals(e.id, e.assets, m.assets + m.webAssets)
            assertEquals(e.id, listOf(e.releaseUrl, e.repoUrl, e.ghcrPage, e.kind), listOf(m.releaseUrl, m.repoUrl, m.ghcrPage, m.kind))
            assertEquals(e.id, e.blocked, m.blocked)
            assertEquals(e.id, e.declaredVersionName, m.versionName)
            assertEquals(e.id, e.declaredVersionCode, m.versionCode)
            assertEquals(e.id, e.libs, m.libs)
            assertEquals(e.id, e.engineLibs, m.engineLibs)
        }
    }

    @Test fun storeRowsGroupsAndShelvesMatch() {
        assertEquals(Fleet.parseStore(b64).map { it.id }, manifest.storeApps.map { it.id })
        val raw = JSONObject(file.readText())
        for ((key, shelves) in listOf("lib_categories" to manifest.libShelves, "app_categories" to manifest.appShelves)) {
            assertEquals(key, raw.getJSONArray(key).length(), shelves.size)
        }
        assertEquals(raw.getJSONArray("groups").length(), manifest.groups.size)
        assertEquals(raw.getJSONArray("catalogue").length(), manifest.references.size)
        assertTrue(manifest.references.all { it.id.isNotEmpty() && it.group.isNotEmpty() })
    }

    @Test fun anUnreadableFileIsNeverAnEmptyFleet() {
        assertNull(FleetManifest.parse("<html>not found</html>"))
        assertNull(FleetManifest.parse("""{"apps":[]}"""))
    }
}
