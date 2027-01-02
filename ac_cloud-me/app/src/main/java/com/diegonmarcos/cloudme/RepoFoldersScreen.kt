package com.diegonmarcos.cloudme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2172 the VIEWER of one Cloud Me repo (`{"id":"repo_folders","role":"vault"}`; the repo name comes from build.json::ui.cloud_me_repos, never from here). The repo is read from the copy
 * Cloud Drive holds on this phone (its IPC door, read only): the strip is the repo's TOP-LEVEL FOLDERS as fetched (RepoFolders.derive), each naming the Cloud Me sections that map onto it;
 * a section whose folder the repo does not have yet stays in the strip, marked "no folder yet". A folder opens as a one-line list (folders first, files after), a file opens as text.
 * Fetching the repo is Profile > Connect and Repos; this page never reaches the network.
 */
@Composable
fun RepoFoldersScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val target = LocalMeTarget.current
    val d = remember { CloudMeRepos.load(ctx) }
    val role = remember(decl) { CloudMeRepos.role(d, decl.optString("role")) }
    val client = remember { RepoWorkspaceClient(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<Loaded?>(null) }
    var folder by rememberSaveable { mutableStateOf("") }
    var sub by rememberSaveable { mutableStateOf("") }
    var file by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(role?.repo, tick) {
        if (role != null) state = withContext(Dispatchers.IO) { runCatching { load(client, role) }.getOrElse { Loaded(null, emptyList(), "could not read the repo: " + (it.message ?: it.javaClass.simpleName)) } }
    }
    Column(modifier.fillMaxSize().testTag("me:repoviewer:" + decl.optString("role"))) {
        if (role == null) { Text("No Cloud Me repo is declared for '" + decl.optString("role") + "' (build.json ui.cloud_me_repos).", color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(12.dp)); return@Column }
        DenseHeader(role.label + " · " + role.repo + (if (role.isPrivate) " · private" else " · public"), state?.top?.size, "me:repoviewer:head")
        val s = state
        if (s == null) { Text("reading the fetched copy", color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(8.dp)); return@Column }
        if (s.path == null) {
            DenseRow(s.problem, "Profile > Repos fetches it: Connect a provider, then Clone it on the Cloud Me page.", KitState.WARN, "me:repoviewer:missing", Modifier.padding(horizontal = 8.dp),
                action = "Open Repos", onAction = { target("page:me-repos/pf-repos-cloudme") })
            return@Column
        }
        val derived = RepoFolders.derive(s.top, role.sections)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            derived.folders.forEach { f ->
                val names = f.sections.mapNotNull { Sections.byId(it)?.label }
                DenseButton(f.folder + (if (names.isEmpty()) "" else " · " + names.joinToString(", ")), "me:repoviewer:folder:" + f.folder) { folder = f.folder; sub = ""; file = "" }
            }
            derived.noFolderYet.forEach { m ->
                DenseButton((Sections.byId(m.section)?.label ?: m.section) + " · no folder yet", "me:repoviewer:nofolder:" + m.section, enabled = false) {}
            }
        }
        if (folder.isBlank()) { Text(derived.folders.size.toString() + " folders in the fetched tree · pick one", color = p.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)); return@Column }
        val rel = listOf(folder, sub).filter { it.isNotBlank() }.joinToString("/")
        val listing by produceListing(client, s.path, rel, tick)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sub.isNotBlank() || file.isNotBlank()) Text("‹ up", color = p.accent, fontSize = 12.sp, modifier = Modifier.clickable { if (file.isNotBlank()) file = "" else sub = sub.substringBeforeLast('/', "") }.testTag("me:repoviewer:up"))
            Text("/" + rel + (if (file.isBlank()) "" else "/$file"), color = p.textSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, modifier = Modifier.weight(1f).testTag("me:repoviewer:path"))
            Text("refresh", color = p.accent, fontSize = 12.sp, modifier = Modifier.clickable { tick++ }.testTag("me:repoviewer:refresh"))
        }
        if (file.isNotBlank()) {
            val text by produceFile(client, s.path, "$rel/$file", tick)
            SelectionContainer { Text(text, color = p.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp).testTag("me:repoviewer:file")) }
        } else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            val l = listing
            if (l == null) item { Text("reading", color = p.textSecondary, fontSize = 12.sp) }
            else if (l.second.isNotBlank()) item { Text(l.second, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:repoviewer:error")) }
            else items(l.first, key = { (if (it.dir) "d/" else "f/") + it.name }) { e ->
                DenseRow((if (e.dir) "▸ " else "") + e.name, if (e.dir) "" else e.size.toString() + " bytes", if (e.dir) KitState.OK else KitState.IDLE, "me:repoviewer:entry:" + e.name,
                    onOpen = { if (e.dir) sub = (if (sub.isBlank()) e.name else "$sub/${e.name}") else file = e.name })
            }
        }
    }
}

/**
 * #2529 one page of the vault (`{"id":"vault_page","title":…,"body":…,"fields":[…],"paths":[…]}`): what it holds, and the names in each
 * of its folders as fetched onto this phone. [paths] names the new folder and the old ones until the vault has moved; a folder the
 * tree lacks is skipped. Names only: a file is opened from ID > Repo.
 */
@Composable
fun VaultPageScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val target = LocalMeTarget.current
    val client = remember { RepoWorkspaceClient(ctx) }
    val paths = remember(decl) { decl.strings("paths") }
    val found by androidx.compose.runtime.produceState<Pair<String, List<Pair<String, List<RepoFolders.Entry>>>>?>(null, decl) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val role = CloudMeRepos.role(CloudMeRepos.load(ctx), "vault") ?: return@runCatching "No vault repo is declared." to emptyList<Pair<String, List<RepoFolders.Entry>>>()
                val repo = load(client, role)
                val root = repo.path ?: return@runCatching repo.problem to emptyList<Pair<String, List<RepoFolders.Entry>>>()
                "" to paths.mapNotNull { dir -> client.readFile(root, "$dir/", RepoWorkspaceViewer.LIST_BYTES).takeIf { it.ok }?.let { dir to RepoFolders.parseListing(it.text) } }
            }.getOrElse { (it.message ?: it.javaClass.simpleName) to emptyList() }
        }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("me:vaultpage")) {
        MeNote(decl.optString("title"), decl.optString("body"))
        MeNote("Fields", decl.strings("fields").joinToString("\n"))
        val f = found
        Column(Modifier.padding(horizontal = 16.dp)) {
            when {
                f == null -> Text("reading the fetched copy", color = p.textSecondary, fontSize = 12.sp)
                f.first.isNotBlank() -> Text(f.first, color = p.textSecondary, fontSize = 12.sp)
                f.second.isEmpty() -> Text("No folder yet: " + paths.firstOrNull().orEmpty(), color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:vaultpage:nofolder"))
                else -> f.second.forEach { (dir, entries) ->
                    Text("/$dir", color = p.textSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    entries.forEach { e -> Text((if (e.dir) "▸ " else "") + e.name, color = p.textPrimary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
                }
            }
            Text("Open in Repo", color = p.accent, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp).clickable { target("page:cfg-infra/vault-repo") })
        }
    }
}

private fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

private data class Loaded(val path: String?, val top: List<RepoFolders.Entry>, val problem: String)

/** Where the fetched copy of [role]'s repo is (Cloud Drive's list of repos on this phone) and its top level, or what is missing. BLOCKS: call on IO. */
private fun load(client: RepoWorkspaceClient, role: CloudMeRepos.Role): Loaded {
    if (!client.isServingAppInstalled()) return Loaded(null, emptyList(), "Cloud Drive is not installed")
    if (!client.isConnected()) return Loaded(null, emptyList(), "Cloud Drive is not answering over IPC")
    val row = client.listRepos().firstOrNull { it.name == role.repo || it.name == role.target } ?: return Loaded(null, emptyList(), role.repo + " is not on this phone")
    val r = client.readFile(row.path, "", RepoWorkspaceViewer.LIST_BYTES)
    return if (r.ok) Loaded(row.path, RepoFolders.parseListing(r.text), "") else Loaded(null, emptyList(), "Cloud Drive could not list " + role.repo + ": " + r.text)
}

object RepoWorkspaceViewer { const val LIST_BYTES = 262_144; const val FILE_BYTES = 262_144 }

@Composable
private fun produceListing(client: RepoWorkspaceClient, path: String, rel: String, tick: Int) = androidx.compose.runtime.produceState<Pair<List<RepoFolders.Entry>, String>?>(null, path, rel, tick) {
    value = null
    value = withContext(Dispatchers.IO) { runCatching { client.readFile(path, "$rel/", RepoWorkspaceViewer.LIST_BYTES).let { if (it.ok) RepoFolders.parseListing(it.text) to "" else emptyList<RepoFolders.Entry>() to it.text } }.getOrElse { emptyList<RepoFolders.Entry>() to (it.message ?: "unreadable") } }
}

@Composable
private fun produceFile(client: RepoWorkspaceClient, path: String, rel: String, tick: Int) = androidx.compose.runtime.produceState("reading", path, rel, tick) {
    value = "reading"
    value = withContext(Dispatchers.IO) { runCatching { client.readFile(path, rel, RepoWorkspaceViewer.FILE_BYTES).text }.getOrElse { it.message ?: "unreadable" } }
}
