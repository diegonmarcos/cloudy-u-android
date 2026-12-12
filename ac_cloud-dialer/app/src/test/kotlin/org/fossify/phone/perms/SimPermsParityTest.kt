package org.fossify.phone.perms

import com.diegonmarcos.superapp.perms.PermAction
import com.diegonmarcos.superapp.perms.PermState
import org.fossify.phone.sim.SimConsolePage
import org.fossify.phone.sim.SimGrant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2102 every permission and grant the SIMs page uses is a row of Cloud Dialer's own Configs > Perms page, and is declared in build.json. */
class SimPermsParityTest {
    private val perms = JSONObject(File("../build.json").readText()).getJSONObject("perms")
    private val needs = (0 until perms.getJSONArray("needs").length()).map { perms.getJSONArray("needs").getString(it) }

    @Test fun everyPermissionTheSimsPageAsksForIsDeclaredOnThePermsPage() {
        for (id in SimConsolePage.GRANT_IDS.toList() + DialerPermsRows.SIM_PAGE_IDS + listOf("phone_state", "phone_numbers", "fine_location"))
            assertTrue("$id is not in build.json perms.needs", id in needs)
    }

    @Test fun theVaultGrantIsDeclaredAndHasARow() {
        val g = perms.getJSONArray("vault_grants")
        val grants = (0 until g.length()).map { g.getJSONObject(it).getString("grant") }
        assertTrue(SimGrant.GRANT in grants)
        val row = DialerPermsRows.simSecrets(false)
        assertEquals(SimGrant.ROW_ID, row.id)
        assertEquals(PermAction.GRANT, row.action)
        assertEquals(PermState.DENIED, row.state)
        assertNull(DialerPermsRows.simSecrets(true).action)
        assertEquals(PermState.UNKNOWN, DialerPermsRows.simSecrets(null).state)
    }

    @Test fun theFleetCatalogueCarriesTheGrant() {
        val fleet = JSONObject(File("../../data/fleet/fleet-perms.json").readText()).getJSONArray("apps")
        val dialer = (0 until fleet.length()).map { fleet.getJSONObject(it) }.first { it.getString("app") == "ac_cloud-dialer" }
        assertTrue(dialer.getJSONArray("vault_grants").toString().contains(SimGrant.GRANT))
    }

    @Test fun theSimsPageNeverStartsCloudAccountForAPermission() {
        val src = File("src/main/kotlin/org/fossify/phone").walkTopDown().filter { it.extension == "kt" }
        val offenders = src.filter { f ->
            val t = f.readText()
            "AccountLaunch" in t || "cloudaccount.OPEN" in t || Regex("putExtra\\(\"page\", \"grants\"\\)").containsMatchIn(t)
        }.map { it.name }.toList()
        assertTrue("Cloud Dialer launches Cloud Account (permissions and grants are asked from its own Perms page): $offenders", offenders.isEmpty())
    }
}
