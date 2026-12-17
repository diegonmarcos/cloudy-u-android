package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.cloudlib.auth.ProviderStatus
import com.diegonmarcos.superapp.profile.ForgeClient
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.profile.AccountDrift
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.RepoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2153 round 2: the rules of the Connect and Repos tabs (status is the real result, IDs per provider, visibility, which provider found a repo) and of the Sync overview. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileScanTest {
    private fun door(name: String, volume: String, remote: RepoWorkspace.Remote?) = ProfileScan.DoorRepo(RepoInfo(name, "/x/$name", volume, "main"), remote)
    private val gh = RepoWorkspace.Remote("github.com", "me", "x")
    private fun forge(repos: List<ForgeClient.OwnRepo>, err: String = "") = ProfileScan.ForgeResult("github", "GitHub", "github.com", true, "me", repos, err)

    @Test fun `a forge that listed repos is connected with its login as ID, a failed call is an error with the real reason`() {
        val ok = ProfileScan.forgeProvider(forge(listOf(ForgeClient.OwnRepo("a", "main", "", "me"))))
        assertEquals(ProfileScan.Status.CONNECTED, ok.status); assertEquals(listOf("me"), ok.ids); assertTrue(ok.actions.contains("Add account"))
        val bad = ProfileScan.forgeProvider(forge(emptyList(), "the credential was refused by 'github' (401)"))
        assertEquals(ProfileScan.Status.ERROR, bad.status); assertEquals("the credential was refused by 'github' (401)", bad.reason)
        val none = ProfileScan.forgeProvider(ProfileScan.ForgeResult("gitea", "Gitea", "git.example", false, "", emptyList(), ""))
        assertEquals(ProfileScan.Status.NOT_CONNECTED, none.status); assertEquals(listOf("Sign in"), none.actions)
    }

    @Test fun `the drive rows come from the IPC scan, split by volume, with the owners of the remotes as IDs`() {
        assertEquals(ProfileScan.CLOUD_DRIVE, ProfileScan.driveProviderOf("store"))
        assertEquals(ProfileScan.EXTERNAL_DRIVE, ProfileScan.driveProviderOf("emulated")); assertEquals(ProfileScan.EXTERNAL_DRIVE, ProfileScan.driveProviderOf("external"))
        val repos = listOf(door("a", "store", gh), door("b", "store", null))
        val p = ProfileScan.driveProvider(ProfileScan.CLOUD_DRIVE, true, true, repos)
        assertEquals(ProfileScan.Status.CONNECTED, p.status); assertEquals(listOf("me@github.com"), p.ids); assertEquals(listOf("Re-scan"), p.actions)
        assertEquals(ProfileScan.Status.NOT_CONNECTED, ProfileScan.driveProvider(ProfileScan.EXTERNAL_DRIVE, true, true, emptyList()).status)
        assertEquals("Cloud Drive is not installed", ProfileScan.driveProvider(ProfileScan.CLOUD_DRIVE, false, false, emptyList()).reason)
        assertEquals(ProfileScan.Status.ERROR, ProfileScan.driveProvider(ProfileScan.CLOUD_DRIVE, true, false, emptyList()).status)
    }

    @Test fun `a repo says which provider found it and the ID in it, and visibility comes from the forge, else the remote, else local only`() {
        val forges = listOf(forge(listOf(ForgeClient.OwnRepo("pub", "main", "", "me", false), ForgeClient.OwnRepo("priv", "main", "", "me", true), ForgeClient.OwnRepo("only", "dev", "", "me", false))))
        val rows = ProfileScan.mergeRepos(listOf(door("priv", "store", gh), door("scratch", "emulated", null), door("unlisted", "external", RepoWorkspace.Remote("github.com", "other", "unlisted"))), emptyList(), forges)
        val by = rows.associateBy { it.name }
        assertEquals(ProfileScan.Visibility.PRIVATE, by.getValue("priv").visibility)
        assertEquals(listOf("Cloud Drive" to "me@github.com", "GitHub" to "me"), by.getValue("priv").sources.map { it.providerLabel to it.accountId })
        assertEquals(ProfileScan.Visibility.PUBLIC, by.getValue("pub").visibility); assertFalse(by.getValue("pub").onPhone)
        assertEquals(ProfileScan.Visibility.LOCAL, by.getValue("scratch").visibility); assertEquals("External drive", by.getValue("scratch").sources.single().providerLabel)
        assertEquals(ProfileScan.Visibility.PRIVATE, by.getValue("unlisted").visibility)   // a remote this forge does not list: not public as far as these credentials know
        assertEquals(listOf("priv", "scratch", "unlisted"), rows.take(3).map { it.name })      // on this phone first
        assertEquals(setOf("priv", "pub", "only", "scratch", "unlisted"), rows.map { it.name }.toSet())
    }

    @Test fun `a sign-in provider's status is the result of its measurement and may hold several IDs`() {
        val row = ProviderStatus.Row("google", "Google", ProviderStatus.State.SIGNED_IN, "signed in as a@x", emptyList())
        val p = ProfileScan.identityProvider("google", "google", "Google", "", row, listOf("a@x", "b@x"), true)
        assertEquals(ProfileScan.Status.CONNECTED, p.status); assertEquals(listOf("a@x", "b@x"), p.ids); assertEquals(listOf("Re-check", "Add account"), p.actions)
        val down = ProfileScan.identityProvider("cloud-authelia", "authelia", "Cloud-Authelia", "fallback", ProviderStatus.Row("authelia", "Authelia", ProviderStatus.State.UNREACHABLE, "not reachable right now", emptyList()), emptyList(), true)
        assertEquals(ProfileScan.Status.ERROR, down.status); assertTrue(down.reason.contains("not reachable right now")); assertEquals(listOf("Sign in"), down.actions)
    }

    @Test fun `the sync overview counts per app and lane and names the state`() {
        val apps = listOf(AccountDrift.App("cloud-mail", "Cloud Mail", listOf("mail")))
        val rows = listOf(SyncEngine.Row("mail.pw", "cloud-mail", SyncEngine.Lane.SECRETS, SyncEngine.State.DRIFTED), SyncEngine.Row("mail.a", "cloud-mail", SyncEngine.Lane.CONFIGS, SyncEngine.State.IN_SYNC))
        val o = SyncReports.overview(rows, apps) { _, l -> if (l == SyncEngine.Lane.CONFIGS) "2026-12-17T10:00:00Z" else "" }.first { it.app == "cloud-mail" }
        assertEquals("drift", o.secrets.state); assertEquals(1, o.secrets.count); assertEquals("in_sync", o.configs.state); assertEquals("2026-12-17T10:00:00Z", o.configs.lastSync)
        assertEquals("none", SyncReports.stateOf(SyncEngine.Cell()))
    }

    @Test fun `a dry run report lists field paths per app and lane, never values`() {
        val apps = listOf(AccountDrift.App("cloud-mail", "Cloud Mail", listOf("mail")))
        val rows = listOf(SyncEngine.Row("mail.pw", "cloud-mail", SyncEngine.Lane.SECRETS, SyncEngine.State.DRIFTED), SyncEngine.Row("mail.sig", "cloud-mail", SyncEngine.Lane.CONFIGS, SyncEngine.State.NEWER_ON_DEVICE))
        val r = SyncReports.build("dryRun", "every app", emptyList(), rows, apps, SyncEngine.plan(rows), true)
        val a = r.apps.first { it.app == "cloud-mail" }
        assertEquals(listOf("mail.pw"), a.secrets.push); assertEquals(listOf("mail.sig"), a.configs.pull)
        assertTrue(SyncReports.appLines(r).any { it.startsWith("Cloud Mail · secrets: push 1 (mail.pw)") })
        assertEquals(r, SyncReports.fromJson(SyncReports.json(r)))
    }
}
