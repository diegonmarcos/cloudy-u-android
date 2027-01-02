package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.wallet.NOT_LOADED
import com.diegonmarcos.superapp.wallet.WalletStore
import com.diegonmarcos.superapp.wallet.payRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #2529 the records of the Vault Scroll pages and the dual-path folders, on invented values. */
@RunWith(RobolectricTestRunner::class)
class VaultScroll2529Test {
    // invented keys: a card draws whatever it holds, so no key list to keep in step
    private val keys = listOf("label", "alpha", "beta_two", "gamma")

    @Test fun `every key of an autofill card is a row, from the dataset or from the pack that holds it`() {
        val card = keys.joinToString(",", "{", "}") { "\"$it\":\"v-$it\"" }
        for (json in listOf("[$card]", "{\"cards\":[$card],\"ids\":{}}")) {
            val record = VaultRecords.cards(json).single()
            assertEquals("v-label", record.title)
            assertEquals(keys.map { "v-$it" }.sorted(), record.rows.map { it.value }.sorted())
        }
        assertEquals(emptyList<Any>(), VaultRecords.cards("not json"))
    }

    @Test fun `a secret's account is its record's title and every cell is a row`() {
        val export = """{"folders":[],"items":[{"type":1,"name":"Example","login":{"username":"someone","password":"fake-passphrase"}}]}"""
        val records = VaultRecords.secrets(export)
        assertTrue(records.any { r -> r.title == "someone" && r.rows.any { it.value == "fake-passphrase" } })
    }

    @Test fun `a pay card with nothing served draws no number`() {
        val card = WalletStore.Card(id = "c", kind = "debit", brand = "Bank", tagline = "Online", accent = 0)
        val rows = payRows(card, null).associate { it.label to it.value }
        assertEquals(NOT_LOADED, rows["Number"]); assertEquals(NOT_LOADED, rows["Expiry"]); assertEquals("Bank · Online", rows["Label"])
        // #2537 every field a card has is a row
        assertEquals(listOf("Label", "Bank", "Kind", "Form", "Network", "Holder", "Number", "Expiry", "CVV", "Account", "Use", "Status", "Card ID"), payRows(card, null).map { it.label })
        assertEquals("DIEGO MARCOS", payRows(card, null, "DIEGO MARCOS").associate { it.label to it.value }["Holder"])
    }

    @Test fun `a section's folder is the new name or the old one, whichever the tree has`() {
        val maps = listOf(CloudMeRepos.SectionMap("pay", "Pay|Money"), CloudMeRepos.SectionMap("secrets", "Secrets|Shared"))
        for (tree in listOf("d\tMoney\nd\tShared", "d\tPay\nd\tSecrets")) {
            val derived = RepoFolders.derive(RepoFolders.parseListing(tree), maps)
            assertEquals(listOf(listOf("pay"), listOf("secrets")), derived.folders.map { it.sections })
            assertEquals(emptyList<CloudMeRepos.SectionMap>(), derived.noFolderYet)
        }
        assertEquals(listOf("pay", "secrets"), RepoFolders.derive(RepoFolders.parseListing("d\tID"), maps).noFolderYet.map { it.section })
    }
}
