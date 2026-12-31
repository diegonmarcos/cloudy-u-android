package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.platformDataSource
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresDecls
import com.diegonmarcos.cloudc3.pages.StoresPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2503 the Stores pages live in libs:c3-stores: C3 is their provider, the declarations are the very same objects and no page was lost on the way. */
class Stores2503LibParityTest {
    @Test fun `the library finds C3's provider and reads every document through it`() {
        assertEquals("com.diegonmarcos.cloudc3.cloud.C3BuildDocs", platformDataSource().javaClass.name)
        for (d in listOf(C3Doc.FLEET_SLICE, C3Doc.API_PROVIDERS, C3Doc.ORCH_FLOW, C3Doc.CONTAINER_PROJECTS, C3Doc.REPOS_DECLARED, C3Doc.DEPLOY_ENGINES)) {
            assertTrue(d.name, C3Data.document(d).isNotBlank())
        }
    }

    @Test fun `C3 and the library parse each declaration once, into the same object`() {
        assertSame(StoresDecls.fleet, Declarations.fleet)
        assertSame(StoresDecls.routes, Declarations.routes)
        assertSame(StoresDecls.fleetEndpoints, Declarations.fleetEndpoints)
        assertSame(StoresDecls.ciTaxonomy, Declarations.ciTaxonomy)
        assertSame(StoresDecls.orchFlow, Declarations.orchFlow)
        assertSame(StoresDecls.containerProjects, Declarations.containerProjects)
        assertTrue(StoresDecls.fleet.vms.isNotEmpty())
        assertTrue(StoresDecls.containerProjects.hostIds.isNotEmpty())
    }

    @Test fun `every board page the app declares is still built by the shared builder`() {
        val pages = listOf(
            "workflows", "actions", "commits", "queues", "builds", "releases", "bin", "images", "memory",
            "tickets_summary", "tickets_hold", "tickets_backlog", "tickets_history", "roadmap_items", "roadmap_timeline", "tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done", "agents_active", "agents_idle", "agents_history",
        )
        val flow = StoresDecls.orchFlow
        val shipKey = StoresBoard.ship(6)
        for (page in pages) {
            val wfIn = StoresBoard.WorkflowsIn(emptyList(), flow, emptyList(), false, 0)
            val i = StoresPages.In(page, wfIn, flow, flow.commitRepos, 1, shipKey, emptyList(), emptyList(), StoresBoard.SHIP_LIMITS.first(), false, false, emptyList())
            assertNotEquals("$page is drawn", "Unknown Stores page $page", StoresPages.board(i, emptyMap(), null, emptyMap(), 0L).headline)
        }
    }
}
