package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2172 Profile > Repos and the repo viewers, from FIXTURES (never from a phone): the Private table is non-empty and shown first, the collapse defaults, no truncation, the
 * Cloud Me filter, the declaration of the five repos in build.json, and the sub-pages of a viewer derived from the folders of a fixture tree.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReposView2172Test {
    private fun entry(name: String, v: ProfileScan.Visibility, onPhone: Boolean = false) =
        ProfileScan.RepoEntry(name, emptyList(), v, "main", "", "clean", onPhone, onPhone, false, "", "", "")

    /** The owner's phone: 62 public and 21 private repos, the public ones listed FIRST (the order that starved Private). */
    private val fixture: List<ProfileScan.RepoEntry> =
        (1..62).map { entry("pub-%02d".format(it), ProfileScan.Visibility.PUBLIC, onPhone = it <= 4) } +
            (1..21).map { entry("pvt-%02d".format(it), ProfileScan.Visibility.PRIVATE) } +
            listOf(entry("scratch", ProfileScan.Visibility.LOCAL, true))

    private val decl: CloudMeRepos.Decl get() = CloudMeRepos.parse(JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("cloud_me_repos").toString())

    @Test fun `the Private table is not empty even when Public is longer than any old row cap, and it comes first`() {
        val g = ReposView.groups(fixture)
        assertEquals(listOf(ProfileScan.Visibility.PRIVATE, ProfileScan.Visibility.PUBLIC, ProfileScan.Visibility.LOCAL), g.map { it.visibility })
        assertEquals(21, g[0].rows.size); assertTrue(g[0].rows.all { it.name.startsWith("pvt-") })
        assertEquals(62, g[1].rows.size)
    }

    @Test fun `no group is cut, whatever its length`() {
        val many = (1..500).map { entry("r$it", ProfileScan.Visibility.PRIVATE) }
        assertEquals(500, ReposView.groups(many).single().rows.size)
        assertEquals(83 + 1, ReposView.groups(fixture).sumOf { it.rows.size })
    }

    @Test fun `Private is open by default, Public is folded, Local only is open`() {
        val g = ReposView.groups(fixture).associate { it.visibility to it.open }
        assertEquals(true, g[ProfileScan.Visibility.PRIVATE]); assertEquals(false, g[ProfileScan.Visibility.PUBLIC]); assertEquals(true, g[ProfileScan.Visibility.LOCAL])
    }

    @Test fun `an empty group is not drawn`() {
        assertEquals(listOf(ProfileScan.Visibility.PUBLIC), ReposView.groups(listOf(entry("a", ProfileScan.Visibility.PUBLIC))).map { it.visibility })
    }

    @Test fun `the declaration names the five repos with the owner's target names, once, in build json`() {
        val d = decl
        assertEquals(listOf("lnktree", "buro", "vault", "data", "configs"), d.roles.map { it.role })
        assertEquals(listOf("cloud-me_lnktree", "cloud-me_buro", "cloud-me_vault", "cloud-me_data", "cloud-me_configs"), d.roles.map { it.target })
        assertEquals(listOf(false, true, true, true, true), d.roles.map { it.isPrivate })
        assertEquals(listOf(true, false, false, false, false), d.roles.map { it.online })
        val ids = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        for (r in d.roles) for (m in r.sections) assertTrue("${r.role} maps section ${m.section}, not declared", m.section in ids)
    }

    @Test fun `the Cloud Me sub-page lists only the cloud me repos, under both name schemes, and All lists everything`() {
        val d = decl
        val rows = listOf("cloud-me-pvt-vault", "cloud-me_data", "cloud-me-pub-profiles-_lnktree", "cloud-me-pvt-tasks", "cloudy-u-android", "diegonmarcos.github.io").map { entry(it, ProfileScan.Visibility.PRIVATE) }
        assertEquals(listOf("cloud-me-pvt-vault", "cloud-me_data", "cloud-me-pub-profiles-_lnktree", "cloud-me-pvt-tasks"), ReposView.subpage(rows, "cloudme", d).map { it.name })
        assertEquals(rows.size, ReposView.subpage(rows, "all", d).size)
        val lines = ReposView.roleLines(rows, d)
        assertEquals(5, lines.size)
        assertEquals("cloud-me-pvt-vault", lines.first { it.role.role == "vault" }.entry?.name)
        assertEquals("cloud-me_data", lines.first { it.role.role == "data" }.entry?.name)      // matched by its target name too
        assertEquals(null, lines.first { it.role.role == "buro" }.entry)                    // the Buro repo does not exist yet
    }

    private val vaultTree = "d\tID\nd\tMoney\nd\tShared\nd\tApks\nd\t.github\nd\tLinux-Terminal\nf\tREADME.md\t120\nf\t.gitignore\t4"

    @Test fun `a viewer's sub-pages are the folders of the fetched tree, mapped sections ride on them, the rest is marked no folder yet`() {
        val role = decl.roles.first { it.role == "vault" }
        val top = RepoFolders.parseListing(vaultTree)
        assertEquals(8, top.size); assertTrue(top.first { it.name == "README.md" }.size == 120L)
        val d = RepoFolders.derive(top, role.sections)
        assertEquals(listOf("Apks", "ID", "Linux-Terminal", "Money", "Shared"), d.folders.map { it.folder })          // derived, dot-folders skipped, files are not pages
        assertEquals(listOf("id"), d.folders.first { it.folder == "ID" }.sections)
        assertEquals(listOf("money"), d.folders.first { it.folder == "Money" }.sections)
        assertEquals(listOf("secrets"), d.folders.first { it.folder == "Shared" }.sections)
        assertEquals(emptyList<String>(), d.folders.first { it.folder == "Apks" }.sections)                          // a folder nobody maps is still a page
        assertEquals(emptyList<CloudMeRepos.SectionMap>(), d.noFolderYet)
    }

    @Test fun `a mapped section whose folder is missing stays in the viewer, marked no folder yet`() {
        val role = decl.roles.first { it.role == "data" }
        val d = RepoFolders.derive(RepoFolders.parseListing("d\tjournal\nd\tlogs"), role.sections)
        assertEquals(listOf("journal", "logs"), d.folders.map { it.folder })
        assertEquals(listOf("media", "bin"), d.noFolderYet.map { it.section })
        // another tree gives another strip: nothing is hard-coded
        assertEquals(listOf("alpha"), RepoFolders.derive(RepoFolders.parseListing("d\talpha"), role.sections).folders.map { it.folder })
        assertEquals(3, RepoFolders.derive(emptyList(), role.sections).noFolderYet.size)
    }

    @Test fun `the listing parser ignores anything that is not a row`() {
        assertEquals(emptyList<RepoFolders.Entry>(), RepoFolders.parseListing(""))
        assertEquals(listOf(RepoFolders.Entry("a", true)), RepoFolders.parseListing("garbage\nd\ta\nd\t\nx\tb"))
    }

    @Test fun `the bar's Profile and Configs pages are the broken-out sections, and Repos has the sub-pages All and Cloud Me`() {
        assertEquals(listOf(listOf("cfg-android", "cfg-desktop", "cfg-infra"), listOf("me-connect", "me-repos", "me-sync")), Sections.bottomPages().takeLast(2))
        assertEquals(listOf("Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"), Sections.bottomPageNames())
        assertEquals(listOf("Android", "Desktop", "Infra", "Connect", "Repos", "Sync"), listOf("cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync").map { Sections.byId(it)!!.label })
        assertEquals(listOf("All", "Cloud Me"), Sections.byId("me-repos")!!.pages.map { it.label })
        assertEquals(listOf("pf-repos-all", "pf-repos-cloudme"), Sections.byId("me-repos")!!.pages.map { it.id })
        assertTrue(Sections.byId("declarative")!!.hosted); assertTrue(Sections.byId("me-profile")!!.hosted)
        assertFalse(Sections.bottom().any { it.hosted })
    }

    @Test fun `Android, Desktop and Infra hold every page the old Configs held, once`() {
        val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONArray("sections")
        fun leaves(o: JSONObject): List<String> = (o.optJSONArray("pages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()).flatMap { p -> if (p.has("pages")) leaves(p) else listOf(p.getString("id")) }
        val sec = (0 until ui.length()).map { ui.getJSONObject(it) }.associateBy { it.getString("id") }
        val old = leaves(sec.getValue("declarative")).toSet()
        val hosted = listOf("cfg-android", "cfg-desktop", "cfg-infra").flatMap { s -> leaves(sec.getValue(s)).mapNotNull { id ->
            val f = JSONObject(BuroLlcTestData.text("data/ui/$s/$id.json").trim().removePrefix("[").removeSuffix("]"))
            if (f.optString("id") == "hosted_page") f.getString("page") else null
        } }
        assertEquals("a page appears in two of Android, Desktop, Infra", hosted.size, hosted.toSet().size)
        assertEquals("nothing of the old Configs is dropped", old, hosted.toSet())
    }
}
