package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.manage.ExternalDrive
import com.diegonmarcos.clouddrive.manage.VolumeProbe
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #2521 account switching, login states, group-by, the Needs-you breakdown and the source volumes, on the real declaration. */
class GitBlocks2521Test {
    @get:Rule val tmp = TemporaryFolder()
    private val root = File("..").let { if (File(it, "build.json").isFile) it else File(".") }
    private val ui = Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val page = Declarations.parseGitPage(ui["sync"]!!.jsonObject["git"])
    private val blocks = GitBlocks.parse(page.page)

    private data class Row(val name: String, val account: String, val facts: RepoFilters.Facts)
    private fun row(name: String, account: String, kind: RepoStatus.Kind, cloned: Boolean = true, private: Boolean? = false) =
        Row(name, account, RepoFilters.Facts(cloned, kind, false, private, false, name = name))
    private val rows = listOf(
        row("cloud-a", "github", RepoStatus.Kind.DIRTY), row("cloud-b", "github", RepoStatus.Kind.DIVERGED, private = true),
        row("front-c", "gitea", RepoStatus.Kind.CONFLICT), row("other", "gitea", RepoStatus.Kind.NOT_CLONED, cloned = false),
    )

    @Test fun theListAndTheCountsFollowTheAccount() {
        assertEquals(listOf("cloud-a", "cloud-b"), GitBlocks.ofAccount(rows, "github") { it.account }.map { it.name })
        assertEquals(listOf("front-c", "other"), GitBlocks.ofAccount(rows, "gitea") { it.account }.map { it.name })
        assertEquals(4, GitBlocks.ofAccount(rows, GitBlocks.ALL) { it.account }.size)
        val cloned = blocks.status.first { it.id == "cloned" }
        assertEquals(1, GitBlocks.count(cloned, page.filters, GitBlocks.ofAccount(rows, "gitea") { it.account }.map { it.facts }))
    }

    @Test fun aCloneGoesToTheAccountOfItsRemoteAndNeverVanishes() {
        val hosts = mapOf("github.com" to "github", "git.diegonmarcos.com" to "gitea")
        assertEquals("gitea", GitBlocks.accountOfUrl("git@git.diegonmarcos.com:o/r.git", hosts, listOf("github", "gitea")))
        assertEquals("github", GitBlocks.accountOfUrl("https://elsewhere.example/o/r", hosts, listOf("github", "gitea")))
        assertEquals("github", GitBlocks.accountOfUrl("", hosts, listOf("github", "gitea")))
    }

    @Test fun aRepositoryFoundBySeveralSourcesIsCountedOnce() =
        assertEquals(listOf("a", "a", "b", "c"), GitBlocks.merge(listOf("a", "a"), listOf("a", "b"), listOf("b", "c")) { it })

    @Test fun needsYouBreaksDownByReason() {
        val facts = rows.map { it.facts }
        assertEquals(3, GitBlocks.count(blocks.needsYou!!, page.filters, facts))
        assertEquals(mapOf("dirty" to 1, "diverged" to 1, "conflict" to 1, "no_upstream" to 0, "error" to 0, "missing" to 0), blocks.reasons.associate { it.id to GitBlocks.count(it, page.filters, facts) })
    }

    @Test fun groupByAndTheFamilyFilter() {
        fun of(by: String, r: Row) = GitBlocks.group(by, r.facts, r.account, page.nameFamilies, "Other")
        assertEquals("", of("none", rows[0]))
        assertEquals("Private", of("visibility", rows[1]))
        assertEquals("cloud", of("family", rows[0]))
        assertEquals("Other", of("family", rows[3]))
        assertEquals("Not cloned", of("clone", rows[3]))
        assertEquals("conflict", of("status", rows[2]))
        assertEquals("Not a hub", of("hub", rows[0]))
        assertEquals("Normal", of("lfs", rows[0]))
        assertEquals("gitea", of("owner", rows[2]))
        val family = GitBlocks.familyFilter(blocks.family, page.nameFamilies)!!
        fun pick(id: String) = RepoFilters.apply(rows, listOf(family), mapOf("family" to id)) { it.facts }.map { it.name }
        assertEquals(listOf("cloud-a", "cloud-b"), pick("cloud"))
        assertEquals(listOf("other"), pick("other"))
    }

    @Test fun theLoginBarSaysSignedInOutOrNotNeeded() {
        val inn = GitBlocks.Login("github", "GitHub", "me", true, "gh sign-in", "repo, workflow", "11:19")
        assertEquals("GitHub @me · Signed in · gh sign-in · scopes repo, workflow · checked 11:19", GitBlocks.loginLine(inn))
        assertEquals("Gitea · Signed out · offline", GitBlocks.loginLine(GitBlocks.Login("gitea", "Gitea", "", false, "x", error = "offline")))
        assertEquals("Cloud: no sign-in needed", GitBlocks.loginLine(GitBlocks.Login("cloud", "Cloud", "", true, "", needsLogin = false)))
        assertEquals("repo, workflow", GitBlocks.ghScopes("""{"hosts":{"github.com":[{"scopes":"repo, workflow"}]}}"""))
    }

    @Test fun theSourcesAreTheDeclaredVolumesWithTheirStateAndRepoCount() {
        val emulated = tmp.newFolder("emulated")
        File(emulated, "GIT/one/.git").mkdirs()
        val probe = object : VolumeProbe {
            override fun emulated(): File = emulated
            override fun terminalHome(): File? = null
            override fun appHome(fleet: String, relative: String): File? = null
            override fun externalDrives(): List<ExternalDrive> = emptyList()
            override fun stat(dir: File): Pair<Long, Long>? = null
        }
        val manage = Declarations.parseManage(ui["manage"]!!.toString())
        val v = GitSources.volumes(manage.local, manage.cloud, probe, null).associateBy { it.id }
        assertEquals(1, v["emulated"]!!.repos.size)
        assertEquals("not plugged", v["external"]!!.state)
        assertTrue(!v["nix"]!!.mounted && !v["gdrive"]!!.mounted && v["gdrive"]!!.cloud)
        assertEquals("emulated", GitSources.idOf(GitStorage.Kind.EMULATED, v.values.toList()))
        assertEquals(GitBlocks.ALL, GitSources.idOf(GitStorage.Kind.STORE, v.values.toList()))
    }
}
