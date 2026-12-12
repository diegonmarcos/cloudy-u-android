package org.fossify.phone.perms

import com.diegonmarcos.superapp.perms.PermAction
import com.diegonmarcos.superapp.perms.PermState
import org.fossify.phone.sim.SimConsolePage
import org.fossify.phone.sim.SimGrant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2102 every permission and grant the SIMs page uses is a row of Cloud Dialer's own Configs > Perms page, and is declared in build.json. */
class SimPermsParityTest {
    // org.json is the android stub on the JVM (returns defaults): kotlinx.serialization reads the files
    private fun json(path: String): JsonObject = Json.parseToJsonElement(File(path).readText()).jsonObject
    private val perms = json("../build.json")["perms"]!!.jsonObject
    private val needs = perms["needs"]!!.jsonArray.map { it.jsonPrimitive.content }

    @Test fun everyPermissionTheSimsPageAsksForIsDeclaredOnThePermsPage() {
        for (id in SimConsolePage.GRANT_IDS.toList() + DialerPermsRows.SIM_PAGE_IDS + listOf("phone_state", "phone_numbers", "fine_location"))
            assertTrue("$id is not in build.json perms.needs", id in needs)
    }

    @Test fun theVaultGrantIsDeclaredAndHasARow() {
        val grants = perms["vault_grants"]!!.jsonArray.map { it.jsonObject["grant"]!!.jsonPrimitive.content }
        assertTrue(SimGrant.GRANT in grants)
        val row = DialerPermsRows.simSecrets(false)
        assertEquals(SimGrant.ROW_ID, row.id)
        assertEquals(PermAction.GRANT, row.action)
        assertEquals(PermState.DENIED, row.state)
        assertNull(DialerPermsRows.simSecrets(true).action)
        assertEquals(PermState.UNKNOWN, DialerPermsRows.simSecrets(null).state)
    }

    @Test fun theFleetCatalogueCarriesTheGrant() {
        val fleet: JsonArray = json("../../data/fleet/fleet-perms.json")["apps"]!!.jsonArray
        val dialer = fleet.map { it.jsonObject }.first { it.getValue("app").jsonPrimitive.content == "ac_cloud-dialer" }
        assertTrue(dialer.getValue("vault_grants").toString().contains(SimGrant.GRANT))
    }

    @Test fun theSimsPageNeverStartsCloudAccountForAPermission() {
        val src = File("src/main/kotlin/org/fossify/phone").walkTopDown().filter { it.extension == "kt" }
        val offenders = src.filter { f ->
            val t = f.readText()
            // the top bar's Account icon (rememberAccountLauncher) is the fleet-wide Account button, not a permission or grant request
            Regex("\\bAccountLaunch\\b").containsMatchIn(t) || "cloudaccount.OPEN" in t || Regex("putExtra\\(\"page\", \"grants\"\\)").containsMatchIn(t)
        }.map { it.name }.toList()
        assertTrue("Cloud Dialer launches Cloud Account (permissions and grants are asked from its own Perms page): $offenders", offenders.isEmpty())
    }
}
