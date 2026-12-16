package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.cloudlib.auth.AuthDeclaration
import com.diegonmarcos.superapp.profile.AccountDevice
import com.diegonmarcos.superapp.profile.AccountDrift
import com.diegonmarcos.superapp.profile.AccountModel
import com.diegonmarcos.superapp.profile.AccountRuntime
import com.diegonmarcos.superapp.profile.AccountStore.Slot
import com.diegonmarcos.superapp.profile.FleetTokenImport
import com.diegonmarcos.superapp.profile.SyncBaseline
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import org.json.JSONObject

/**
 * #2091 P4 SYNC, the run (Cloud Me's, it was Cloud Account's): the repo file is read THROUGH CLOUD DRIVE'S DOOR (never a forge call), landed as the
 * server file S, every app is read over the fleet IPC (R), [SyncEngine] says where each field stands and Sync now moves it over the same IPC:
 * repo to device (push, both lanes), device to repo (pull, configs only, committed back through the door), and the fleet mesh token (vault to
 * Cloud Me's credential store, which Cloud C3 Webserver takes). The declared repo and file are libs:auth's baked config source (auth.config_source.git),
 * the lane markers are the page's `secret_markers`: nothing is named here. No value is ever put in a line.
 */
object SyncRun {
    data class Snapshot(val rows: List<SyncEngine.Row>, val apps: List<AccountDrift.App>, val plan: SyncEngine.Plan, val line: String)

    /** Cloud Drive's name for the repo and the file in it: libs:auth's declared git config source. */
    fun source(): Pair<String, String> = AuthDeclaration.configSource.let { it.gitRepo.substringAfterLast('/') to it.gitPath }

    private fun repoPath(client: RepoWorkspaceClient, name: String): String? = client.listRepos().firstOrNull { it.name == name }?.path

    /** Reads the declared file through the door and lands it as S (and files the fleet mesh token it carries). Returns the one line saying what happened. BLOCKS. */
    fun fetchServer(ctx: Context, client: RepoWorkspaceClient): String = fetchServerLine(ctx, client).also { line ->
        // #2080 R3 a read that failed needs the owner: queue its code (the drain sends it)
        SyncAlerts.fetchCode(line)?.let { SyncAlerts.report(ctx, it) }
    }

    private fun fetchServerLine(ctx: Context, client: RepoWorkspaceClient): String {
        val (repo, rel) = source()
        val path = repoPath(client, repo) ?: return "✗ Cloud Drive holds no repository $repo: clone it in Connect > Repos"
        val r = client.readFile(path, rel)
        if (!r.ok) return "✗ the door refused $repo/$rel: ${r.text.take(120)}"
        val body = runCatching { JSONObject(r.text) }.getOrNull() ?: return "✗ $repo/$rel is not a JSON document"
        val bundle = body.optJSONObject("bundle") ?: body
        val token = FleetTokenImport.land(ctx, bundle)
        SyncAlerts.tokenCode(token)?.let { SyncAlerts.report(ctx, it) }
        AccountModel.landBundle(ctx, body, "Cloud Drive")?.let { return "✗ $repo/$rel has an unknown schema version $it: nothing landed" }
        return "✓ $repo/$rel read through Cloud Drive (fleet token: ${token.name.lowercase().replace('_', ' ')})"
    }

    fun snapshot(ctx: Context, markers: List<String>): Snapshot {
        val model = AccountModel.get(ctx)
        val repo = model.leavesOf(Slot.S)
        val rows = SyncEngine.classify(repo, model.leavesOf(Slot.R), AccountRuntime.observed(model.runtime()?.apps), SyncBaseline.load(ctx), markers, model.apps)
        val plan = SyncEngine.plan(rows)
        return Snapshot(rows, model.apps, plan, SyncEngine.line(plan))
    }

    /** Fetch S, read every app (R), classify. BLOCKS (binder reads): IO only. */
    fun refresh(ctx: Context, client: RepoWorkspaceClient, markers: List<String>): Pair<String, Snapshot> {
        val fetched = fetchServer(ctx, client)
        if (fetched.startsWith("✗")) { SyncAlerts.drain(ctx); return fetched to snapshot(ctx, markers) }
        AccountModel.get(ctx).refreshRuntime()
        val snap = snapshot(ctx, markers)
        SyncAlerts.reportAll(ctx, SyncAlerts.rowCodes(snap.rows))
        SyncAlerts.drain(ctx)
        return fetched to snap
    }

    /**
     * #2153 what one Sync button moves: [lanes] / [app] narrow the plan to one lane or one app (null = all), [push] is repo to the apps, [pull] is a newer
     * device value back to the repo ("Push changes back"). The default moves everything, as Sync now always did.
     */
    data class Scope(val lanes: Set<SyncEngine.Lane>? = null, val app: String? = null, val push: Boolean = true, val pull: Boolean = true) {
        fun allows(row: SyncEngine.Row) = (lanes == null || row.lane in lanes) && (app == null || row.app == app)
    }

    /** SYNC NOW: refresh, then move the plan, then read back and remember what is in sync. Lines only. BLOCKS. */
    fun run(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, scope: Scope = Scope()): List<String> {
        val lines = ArrayList<String>()
        val (fetched, snap) = refresh(ctx, client, markers)
        lines += fetched
        if (fetched.startsWith("✗")) return lines
        var writeBackRefused = false
        val model = AccountModel.get(ctx)
        val allowed = snap.rows.filter { scope.allows(it) }.map { it.path }.toSet()
        val plan = snap.plan.let { it.copy(push = if (scope.push) it.push.filter { p -> p in allowed } else emptyList(), pull = if (scope.pull) it.pull.filter { p -> p in allowed } else emptyList()) }
        lines += "plan: " + SyncEngine.line(plan)
        if (plan.push.isNotEmpty()) lines += model.pushServerToRuntime(plan.push).lines().map { "push: $it" }
        if (plan.pull.isNotEmpty()) {
            lines += "pull: " + model.pullRuntimeToLocal(plan.pull)
            val back = commitBack(ctx, client, model)
            writeBackRefused = back.any { it.startsWith("pull: ✗") || it.contains("push refused") }
            lines += back
        }
        val after = snapshot(ctx, markers)
        val settled = after.rows.filter { it.state == SyncEngine.State.IN_SYNC }.map { it.path }.toSet()
        val repo = model.leavesOf(Slot.S)
        SyncBaseline.save(ctx, SyncEngine.rebase(SyncBaseline.load(ctx), repo, plan.push.filter { it in settled }, plan.pull.filter { it in settled }))
        SyncAlerts.reportAll(ctx, SyncAlerts.afterSyncCodes(after.rows, writeBackRefused))
        SyncAlerts.drain(ctx)
        lines += "after: " + SyncEngine.line(after.plan) + " (" + after.rows.count { it.state == SyncEngine.State.IN_SYNC } + " in sync)"
        return lines
    }

    /** The declared copy L, committed back to the repo file through the door (write, commit, push). */
    private fun commitBack(ctx: Context, client: RepoWorkspaceClient, model: AccountModel): List<String> {
        val device = AccountDevice.id(ctx)
        val (target, bytes, message) = model.uploadPlan(device) ?: return listOf("pull: ✗ no saved local copy to commit")
        val name = target.repo.substringAfterLast('/')
        val path = repoPath(client, name) ?: return listOf("pull: ✗ Cloud Drive holds no repository $name")
        val w = client.writeFile(path, target.path, String(bytes))
        if (!w.ok) return listOf("pull: ✗ the door refused the write: ${w.text.take(120)}")
        val c = client.commit(path, message)
        if (!c.ok) return listOf("pull: ✗ the door refused the commit: ${c.text.take(120)}")
        val p = client.push(path)
        return listOf(if (p.ok) "pull: ✓ committed and pushed ${target.path} through Cloud Drive" else "pull: committed ${target.path}, push refused: ${p.text.take(120)}")
    }
}
