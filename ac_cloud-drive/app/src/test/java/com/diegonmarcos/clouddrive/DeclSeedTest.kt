package com.diegonmarcos.clouddrive

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1562 Cloud Drive's declarations (sync, files, manage, general, legacy routes, mount keeper, auth applies) are served datasets with a bundled
 * cold-start seed. build.json stays the source: each seed is what build.json derives (the rules app/build.gradle baked them with: top-level `_` keys
 * dropped), the served copy in data/fleet is byte-identical to the seed, the manifest serves it to this package, and [Declarations] reads the seed when
 * nothing is served. A first run, offline, shows the same declarations as a synced one.
 */
class DeclSeedTest {
    private val json = Json
    private val module = File(".").canonicalFile.let { if (File(it, "build.json").exists()) it else it.parentFile }
    private val build = json.parseToJsonElement(File(module, "build.json").readText()) as JsonObject
    private val seeds = File(module, "app/src/main/assets/seed")
    private val served = File(module, "../data/fleet/app/com.diegonmarcos.clouddrive")
    private fun obj(e: JsonElement?) = (e as? JsonObject) ?: JsonObject(emptyMap())
    private fun pub(o: JsonObject) = JsonObject(o.filterKeys { !it.startsWith("_") })
    private val ui = obj(build["ui"])

    private val expected: Map<String, JsonElement> = mapOf(
        "decl-sync" to pub(obj(ui["sync"])), "decl-files" to pub(obj(ui["files"])), "decl-manage" to pub(obj(ui["manage"])),
        "decl-general" to pub(obj(ui["general"])), "decl-mount-keeper" to pub(obj(build["mount_keeper"])),
        "decl-auth-applies" to obj(obj(build["auth"])["applies"]),
        "decl-legacy-routes" to JsonObject(mapOf("routes" to (ui["legacy_routes"] ?: JsonArray(emptyList())))),
    )

    private fun body(text: String): JsonElement = JsonObject((json.parseToJsonElement(text) as JsonObject).filterKeys { it != "schemaVersion" })

    @Test fun eachSeedIsWhatBuildJsonDerivesAndIsServedByteForByte() {
        assertEquals(7, expected.size)
        for ((name, want) in expected) {
            val seed = File(seeds, "$name.json").readText()
            assertEquals("$name: the seed must be what build.json derives (run ac_cloud-drive/tools/gen-decl-seeds.py write)", want, body(seed))
            assertEquals("$name: schemaVersion", 1, ((json.parseToJsonElement(seed) as JsonObject)["schemaVersion"] as JsonPrimitive).int)
            assertEquals("$name: the served copy and the seed are byte-identical", File(served, "$name.json").readText(), seed)
        }
    }

    @Test fun theManifestServesEachDatasetToThisPackageAlone() {
        val apps = obj(json.parseToJsonElement(File(module, "../data/fleet/manifest.json").readText()).let { (it as JsonObject)["apps"] })
        val mine = (apps["com.diegonmarcos.clouddrive"] as JsonArray).map { (it as JsonPrimitive).content }
        assertTrue(mine.containsAll(expected.keys))
    }

    @Test fun declarationsReadTheSeedWhenNothingIsServed() {
        assertTrue("sync declaration present", Declarations.decl("decl-sync").contains("\"mounts\""))
        assertEquals(expected.getValue("decl-mount-keeper"), body(Declarations.decl("decl-mount-keeper")))
        assertEquals((ui["legacy_routes"] as JsonArray).size, (json.parseToJsonElement(Declarations.declLegacyRoutes()) as JsonArray).size)
        assertTrue(Declarations.authApplies.isNotEmpty())
        assertTrue(Declarations.files.toString().isNotBlank())
    }
}
