package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.accountui.AccountUiPage
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRowAction
import com.diegonmarcos.superapp.fleetconfigs.ConfigsSubheading
import com.diegonmarcos.superapp.fleetconfigs.ConfigsTable
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2091 P3 Profile > Repos > Repo state, commit and push (a detail of the Repos tab): the repositories Cloud Drive holds (Cloud Me keeps no clone), their status read over
 * Drive's IPC door, and the door's commit and push on a registered clone. Which repositories belong to the cloud-me family is the
 * page file's `repo_prefix` / `skip_prefix` (data/ui/me-profile/connect/connect-repos.json), the same declaration as
 * ac_cloud-drive/build.json::ui.repo_door.hold (test-connect-2091.sh pins them together). Below the list sits the shared Repos page
 * (libs:account-ui configs/repos: the owner's GitHub repos, read and written with the owner's token).
 */
@Composable
fun ConnectReposScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val client = remember { RepoWorkspaceClient(ctx) }
    val prefix = decl.optString("repo_prefix")
    val skip = decl.optString("skip_prefix")
    var rows by remember { mutableStateOf<List<RepoWorkspace.RepoInfo>>(emptyList()) }
    var drive by remember { mutableStateOf("checking") }
    var note by remember { mutableStateOf("") }
    var message by remember { mutableStateOf(decl.optString("commit_message", "cloud-me: update")) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        val (installed, list) = withContext(Dispatchers.IO) { client.isServingAppInstalled() to client.listRepos() }
        drive = if (!installed) "Cloud Drive is not installed" else if (list.isEmpty()) "Cloud Drive answers, no repository listed yet" else "Cloud Drive holds ${list.size} repositories"
        rows = list.filter { it.name.startsWith(prefix) && (skip.isEmpty() || !it.name.startsWith(skip)) }.sortedBy { it.name }
    }
    fun door(label: String, call: () -> RepoWorkspace.DoorReply) = scope.launch {
        val r = withContext(Dispatchers.IO) { call() }
        note = label + ": " + (if (r.ok) "started" else r.text)
        tick++
    }
    // the Drive card scrolls inside a bounded box, so the shared page below (which may scroll itself) never sits in an unbounded scroll parent
    Column(modifier.fillMaxSize().testTag("me:connect-repos"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        ConfigsCard("Repos in Cloud Drive", c) {
            ConfigsRow("Holder", drive, c)
            ConfigsRow("Family", prefix.ifEmpty { "all" } + "*", c)
            if (note.isNotEmpty()) ConfigsSubheading(note, c)
            OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("me:connect-repos:message"), label = { androidx.compose.material3.Text("Commit message") }, singleLine = true)
            ConfigsTable(
                listOf("Repo", "Volume", "Branch", "State"),
                rows.map { listOf(it.name, it.volume, it.branch, it.state.ifEmpty { "-" }) }, c,
                rowActions = { i ->
                    val r = rows.getOrNull(i) ?: return@ConfigsTable emptyList()
                    listOf(
                        ConfigsRowAction("Commit all", "me:connect-repos:commit:${r.name}") { door("Commit ${r.name}") { client.commit(r.path, message) } },
                        ConfigsRowAction("Push", "me:connect-repos:push:${r.name}") { door("Push ${r.name}") { client.push(r.path) } },
                        ConfigsRowAction("Refresh", "me:connect-repos:refresh:${r.name}") { tick++ },
                    )
                },
            )
            if (rows.isNotEmpty()) rows.forEach { ConfigsRow(it.name, it.summary.ifEmpty { it.path }, c) }
        }
      }
        Box(Modifier.weight(1f).fillMaxWidth()) { AccountUiPage(decl.optString("section", "configs"), decl.optString("page", "repos")) { _, _ -> } }
    }
}
