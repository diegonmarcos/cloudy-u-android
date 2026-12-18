package com.diegonmarcos.superapp.accountpage

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2159 nav shape of the Account page and the Setup > Apps entry, read from build.json the way the shell does:
 * `profile` declares tabs [profile-connect, profile-sync, profile-credentials] (drawn by the shared strip), the tile opens page:config/profile and nothing
 * launches the retired app. test-account-page-parity.sh holds the same rules statically and with mutants.
 */
class AccountPageNavTest {
    private val project = File(System.getProperty("user.dir")).parentFile
    private val build = JSONObject(File(project, "build.json").readText())
    private fun sections() = build.getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun pages(): Map<String, JSONObject> = sections().first { it.getString("id") == "config" }.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.associateBy { it.getString("id") }

    @Test fun `the Account page is a strip over Connect, Sync and the credential Profile`() {
        val p = pages().getValue("profile")
        val tabs = p.getJSONArray("tabs").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf(AccountPageModel.PAGE_CONNECT, AccountPageModel.PAGE_SYNC, AccountPageModel.PAGE_PROFILE), tabs)
        assertEquals(listOf("Connect", "Sync", "Profile"), tabs.map { pages().getValue(it).getString("label") })
        tabs.forEach { assertTrue(it, pages().getValue(it).optBoolean("hidden")) }
    }

    @Test fun `the Setup Apps entry opens the page and not the retired app`() {
        val p = pages().getValue("profile")
        assertEquals("Apps", p.getString("group")); assertEquals("Account", p.getString("label"))
        assertFalse(p.has("action")); assertFalse(p.optBoolean("hidden"))
        // a page tile with no action opens page:config/<id>
        assertEquals("config/profile", pages().getValue("profile-app").getString("redirect"))
        val targets = sections().flatMap { s -> s.optJSONArray("tile_groups")?.let { g -> (0 until g.length()).flatMap { i -> g.getJSONObject(i).getJSONArray("tiles").let { t -> (0 until t.length()).map { t.getJSONObject(it) } } } } ?: emptyList() }
        assertEquals(setOf("page:config/profile"), targets.filter { it.optString("id") in setOf("configs-account", "configs-profile") }.map { it.getString("target") }.toSet())
        assertTrue(targets.none { it.optString("target") == "extapp:cloud-account" })
    }

    @Test fun `the Profile tab is routed to the page that draws the shared credential Profile`() {
        val src = File(project, "app/src/main/java/com/diegonmarcos/superapp")
        assertTrue(File(src, "launcher/SectionPages.kt").readText().contains("pageId == \"profile-credentials\" -> com.diegonmarcos.superapp.accountpage.AccountPageFragment.newInstance(pageId)"))
        val frag = File(src, "accountpage/AccountPageFragment.kt").readText()
        assertTrue(frag.contains("AccountPageModel.PAGE_PROFILE -> AppProfileView("))
        assertEquals("profile-credentials", AccountPageModel.PAGE_PROFILE)
        // the page does not write a credential Profile of its own beside the shared one
        assertFalse(frag.contains("AppProfileContract") || frag.contains("AccountClient.appProfile"))
    }
}
