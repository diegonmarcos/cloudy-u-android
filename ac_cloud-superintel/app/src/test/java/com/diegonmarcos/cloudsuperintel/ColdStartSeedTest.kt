package com.diegonmarcos.cloudsuperintel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #1562 The cold-start seed (pages, mcp, plugins) is a byte copy of the served dataset, so a first run shows the same pages as a synced one. */
class ColdStartSeedTest {
    private fun seed(n: String) = File("src/main/assets/${AiData.SEED_DIR}$n.json").readText()

    @Test fun seedIsByteIdenticalToTheServedDataset() {
        for (n in listOf("pages", "mcp", "plugins", "directory")) assertEquals(n, Data.asset("$n.json"), seed(n))
    }

    /** #1477 the agent list and the API accounts are served too; their seeds stay at the asset paths libs:ai and the pages always read. */
    @Test fun agentsAndAccountsSeedsAreByteCopiesOfTheServedDatasets() {
        assertEquals(Agents.ASSET, AiData.seedPath(Agents.DATASET))
        assertEquals(ApiAccounts.ASSET, AiData.seedPath(ApiAccounts.DATASET))
        for (ds in listOf(Agents.DATASET, ApiAccounts.DATASET)) {
            val seed = File("src/main/assets/${AiData.seedPath(ds)}").readText()
            assertEquals(ds, Data.asset("$ds.json"), seed)
            assertTrue("$ds carries schemaVersion (the served copy is validated before it is used)", org.json.JSONObject(seed).optInt("schemaVersion") >= 1)
        }
        assertTrue(Agents.parse(Data.asset("${Agents.DATASET}.json")).isNotEmpty())
        assertTrue(ApiAccounts.parse(Data.asset("${ApiAccounts.DATASET}.json")).isNotEmpty())
    }

    @Test fun seedPagesParseAndEveryRowsPageHasGroups() {
        val pages = AiData.pages(seed("pages"))
        assertTrue(pages.isNotEmpty())
        for ((_, p) in pages.filter { it.value.kind == AiData.KIND_ROWS }) for (s in p.sources) {
            val ds = s.asset.removePrefix("ai/").removeSuffix(".json")
            if (ds in setOf("mcp", "plugins")) assertTrue(s.asset, AiData.groups(seed(ds), s.groups).isNotEmpty())
        }
    }
}
