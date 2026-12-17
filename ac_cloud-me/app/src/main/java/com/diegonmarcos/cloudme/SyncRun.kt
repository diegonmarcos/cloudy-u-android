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
    fun fetchServer(ctx: Context, client: RepoWorkspaceClient, file: Boolean = true): String = fetchServerLine(ctx, client, file).also { line ->
        // #2080 R3 a read that failed needs the owner: queue its code (the drain sends it); a dry run reports nothing
        if (file) SyncAlerts.fetchCode(line)?.let { SyncAlerts.report(ctx, it) }
    }

    /** [file] false (a dry run): the repo file is read and its copy S refreshed, but the fleet token is NOT filed. */
    private fun fetchServerLine(ctx: Context, client: RepoWorkspaceClient, file: Boolean): String {
        val (repo, rel) = source()
        val path = repoPath(client, repo) ?: return "✗ Cloud Drive holds no repository $repo: clone it in Connect > Repos"
        val r = client.readFile(path, rel)
        if (!r.ok) return "✗ the door refused $repo/$rel: ${r.text.take(120)}"
        val body = runCatching { JSONObject(r.text) }.getOrNull() ?: return "✗ $repo/$rel is not a JSON document"
        val bundle = body.optJSONObject("bundle") ?: body
        val token = if (file) FleetTokenImport.land(ctx, bundle) else FleetTokenImport.Outcome.UNCHANGED
        if (file) SyncAlerts.tokenCode(token)?.let { SyncAlerts.report(ctx, it) }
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
    fun refresh(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, dry: Boolean = false): Pair<String, Snapshot> {
        val fetched = fetchServer(ctx, client, file = !dry)
        if (fetched.startsWith("✗")) { if (!dry) SyncAlerts.drain(ctx); return fetched to snapshot(ctx, markers) }
        AccountModel.get(ctx).refreshRuntime()
        val snap = snapshot(ctx, markers)
        if (!dry) { SyncAlerts.reportAll(ctx, SyncAlerts.rowCodes(snap.rows)); SyncAlerts.drain(ctx) }
        return fetched to snap
    }

    /**
     * #2153 what one Sync button moves: [lanes] / [app] narrow the plan to one lane or one app (null = all), [push] is repo to the apps, [pull] is a newer
     * device value back to the repo ("Push changes back"). The default moves everything, as Sync now always did.
     */
    data class Scope(val lanes: Set<SyncEngine.Lane>? = null, val app: String? = null, val push: Boolean = true, val pull: Boolean = true) {
        fun allows(row: SyncEngine.Row) = (lanes == null || row.lane in lanes) && (app == null || row.app == app)
    }

    /** What a run did: its lines, the rows it saw before moving anything, and the plan it carried out (narrowed by the scope). */
    data class Outcome(val lines: List<String>, val rows: List<SyncEngine.Row>, val apps: List<AccountDrift.App>, val plan: SyncEngine.Plan?)

    /** SYNC NOW: refresh, then move the plan, then read back and remember what is in sync. Lines only. BLOCKS. */
    fun run(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, scope: Scope = Scope()): List<String> = execute(ctx, client, markers, scope).lines

    fun execute(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, scope: Scope = Scope()): Outcome {
        val lines = ArrayList<String>()
        val (fetched, snap) = refresh(ctx, client, markers)
        lines += fetched
        if (fetched.startsWith("✗")) return Outcome(lines, snap.rows, snap.apps, null)
        var writeBackRefused = false
        val model = AccountModel.get(ctx)
        val plan = SyncReports.narrow(snap.plan, snap.rows, scope)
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
        // #2153 the last sync of each (app, lane) in scope that ends with nothing left to move
        SyncLast.remember(ctx, after.rows.filter { scope.allows(it) }.groupBy { it.app to it.lane }.filter { (_, r) -> r.all { it.state == SyncEngine.State.IN_SYNC } }.keys)
        lines += "after: " + SyncEngine.line(after.plan) + " (" + after.rows.count { it.state == SyncEngine.State.IN_SYNC } + " in sync)"
        return Outcome(lines, snap.rows, snap.apps, plan)
    }

    /** #2153 DRY RUN: reads the repo file and every app (the fleet token is not filed) and says, per app and lane, exactly which fields a run would push and pull. Writes nothing to an app or the repo. BLOCKS. */
    fun dryRun(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, scope: Scope = Scope()): SyncReports.Report {
        val (fetched, snap) = refresh(ctx, client, markers, dry = true)
        val plan = SyncReports.narrow(snap.plan, snap.rows, scope)
        val lines = listOf(fetched, "dry run: nothing is written; " + SyncEngine.line(plan))
        return SyncReports.save(ctx, SyncReports.build("dryRun", SyncReports.scopeText(scope), lines, snap.rows, snap.apps, plan, !fetched.startsWith("✗")))
    }

    /** #2153 a real run with its report (the lines it printed and, per app and lane, what it moved). */
    fun runWithReport(ctx: Context, client: RepoWorkspaceClient, markers: List<String>, scope: Scope, mode: String): SyncReports.Report {
        val o = execute(ctx, client, markers, scope)
        return SyncReports.save(ctx, SyncReports.build(mode, SyncReports.scopeText(scope), o.lines, o.rows, o.apps, o.plan ?: SyncEngine.Plan(emptyList(), emptyList(), emptyList()), o.plan != null && o.lines.none { it.contains("✗") }))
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
