package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRowAction
import com.diegonmarcos.superapp.fleetconfigs.ConfigsSubheading
import com.diegonmarcos.superapp.fleetconfigs.ConfigsTable
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2091 P3 Configs > Profile > Connect > Repo keys: Cloud Me FETCHES the private-repo keys (the forge token, the deploy key and the owner's ssh
 * key, each read from the App credential the page file declares) and HANDS them to Cloud Drive over the door; Drive then clones every held
 * cloud-me repository with them (the per-row Clone and Clone missing run Drive's own clone job). Rules are [RepoKeys]'s. No value is drawn.
 */
@Composable
fun ConnectKeysScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val client = remember { RepoWorkspaceClient(ctx) }
    val sources = remember(decl) { RepoKeys.sources(decl) }
    var fetched by remember { mutableStateOf<List<RepoKeys.Fetched>>(emptyList()) }
    var reply by remember { mutableStateOf<RepoWorkspace.DoorReply?>(null) }
    var held by remember { mutableStateOf<List<RepoWorkspace.HeldRepo>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { held = withContext(Dispatchers.IO) { client.heldRepos() } }
    fun fetchAndHand() = scope.launch {
        val (f, r) = withContext(Dispatchers.IO) {
            val got = sources.map { s -> AccountClient.credential(ctx, s.credential, s.label).let { RepoKeys.Fetched(s.kind, it.value, it.line) } }
            got to RepoKeys.handOver(got, decl.optString("user"))?.let { client.handKeys(it) }
        }
        fetched = f; reply = r; tick++
    }
    fun clone(name: String) = scope.launch {
        val r = withContext(Dispatchers.IO) { client.cloneRepo(name) }
        note = "Clone $name: " + r.text; tick++
    }
    Column(modifier.fillMaxSize().testTag("me:connect-keys").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ConfigsCard("Repo keys", c) {
            ConfigsSubheading(decl.optString("body"), c)
            ConfigsRow("Source", "Cloud Account > App credentials (signed-in owner)", c)
            ConfigsRow("Holder", "Cloud Drive (keystore-backed store, never read back)", c)
            ConfigsSubheading(RepoKeys.summary(fetched, reply), c)
            ConfigsTable(listOf("Key", "State", "From"), sources.map { s -> fetched.firstOrNull { it.kind == s.kind }?.row(s.label) ?: listOf(s.label, "not fetched", s.credential) }, c)
            ConfigsRow("Fetch and hand to Cloud Drive", "tap", c, Modifier.testTag("me:connect-keys:fetch"), onClick = { fetchAndHand() })
        }
        ConfigsCard("Repos Cloud Drive holds", c) {
            if (note.isNotEmpty()) ConfigsSubheading(note, c)
            ConfigsTable(
                listOf("Repo", "On disk", "Keys in Drive"),
                held.map { listOf(it.name, if (it.cloned) "cloned" else "missing", if (it.keys) "held" else "none") }, c,
                rowActions = { i ->
                    val r = held.getOrNull(i) ?: return@ConfigsTable emptyList()
                    listOfNotNull(
                        ConfigsRowAction("Clone", "me:connect-keys:clone:${r.name}") { clone(r.name) }.takeIf { !r.cloned },
                        ConfigsRowAction("Refresh", "me:connect-keys:refresh:${r.name}") { tick++ },
                    )
                },
            )
            ConfigsRow("Clone missing", RepoKeys.toClone(held).size.toString() + " to clone", c, Modifier.testTag("me:connect-keys:clone-missing"), onClick = { RepoKeys.toClone(held).forEach { clone(it) } })
        }
    }
}
