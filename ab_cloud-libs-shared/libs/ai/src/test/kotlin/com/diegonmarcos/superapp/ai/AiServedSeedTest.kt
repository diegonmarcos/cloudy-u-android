package com.diegonmarcos.superapp.ai

import com.diegonmarcos.superapp.fleetdata.SchemaCheck
import com.diegonmarcos.superapp.fleetdata.Seeded
import com.diegonmarcos.superapp.fleetdata.ServedDecl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1562 the cold-start seed of the shared AI declarations: each seed (the lib's asset) is a BYTE COPY of the served dataset in data/fleet, carries
 * its schemaVersion, parses with the real parsers, and the manifest serves it to every consumer; a served copy that does not parse never replaces a
 * seed that does. Offline first run = the seed alone is a complete, working declaration.
 */
class AiServedSeedTest {
    private val assets = File("src/main/assets")
    private val fleet = File("../../../data/fleet")

    @Test fun everySeedIsAByteCopyOfItsServedDatasetWithASchemaVersion() {
        assertEquals(setOf("ai-design", "ai-tasks", "ai-catalogue", "model-tabs", "models-snapshot"), AiServed.SEED.keys)
        for ((ds, path) in AiServed.SEED) {
            val seed = File(assets, path).readText()
            assertEquals("$ds: the seed and data/fleet/$ds.json must be byte-identical", File(fleet, "$ds.json").readText(), seed)
            assertTrue("$ds schemaVersion", SchemaCheck.check(seed, 1) is SchemaCheck.Result.Ok)
        }
    }

    @Test fun theManifestServesEachToEveryConsumer() {
        val shared = JSONObject(File(fleet, "manifest.json").readText()).getJSONObject("shared")
        for (ds in AiServed.SEED.keys) {
            val e = shared.getJSONObject(ds)
            assertEquals(ds, 3, e.getInt("tier")); assertEquals(ds, "*", e.getJSONArray("consumers").getString(0))
        }
    }

    @Test fun theSeedAloneIsACompleteWorkingDeclaration() {
        val design = AiDesign.parse(File(assets, AiServed.SEED.getValue("ai-design")).readText())
        assertTrue(design.controls.isNotEmpty())
        val tasks = AiDesign.parseTasks(File(assets, AiServed.SEED.getValue("ai-tasks")).readText())
        assertTrue(tasks.isNotEmpty())
        assertTrue(AiCatalogue.parse(File(assets, AiServed.SEED.getValue("ai-catalogue")).readText(), tasks).groups.isNotEmpty())
        val tabs = AiModelTabs.parse(File(assets, AiServed.SEED.getValue("model-tabs")).readText(), File(assets, AiServed.SEED.getValue("models-snapshot")).readText())
        assertTrue(tabs.order.isNotEmpty())
    }

    @Test fun aServedCopyThatDoesNotParseNeverReplacesTheSeedAndAGoodOneAlwaysDoes() {
        val seedText = File(assets, AiServed.SEED.getValue("ai-design")).readText()
        val seed = AiDesign.parse(seedText)
        val broken = runCatching { AiDesign.parse("""{"schemaVersion":1}""") }.getOrNull()
        assertEquals(Seeded.Seed(seed), ServedDecl.resolve(broken, seed))
        val served = AiDesign.parse(seedText)
        assertTrue(ServedDecl.resolve(served, seed).isServed)
    }
}
