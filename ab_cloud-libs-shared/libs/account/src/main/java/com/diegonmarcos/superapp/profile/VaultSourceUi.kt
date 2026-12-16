package com.diegonmarcos.superapp.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitActionBar
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitDates
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSelectableTile
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.KitStatusBanner
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Test tags of Connect's top-level "Vault source" page (#2080). */
object VaultSourceTags {
    const val PAGE = "source:page"
    const val ACTIVE = "source:active"
    fun option(kind: String) = "source:option:$kind"
    fun row(id: String) = "source:active:$id"
    const val PICK = "source:pick"
    fun mount(name: String) = "source:mount:$name"
    const val FETCH = "source:fetch"
    const val STATUS = "source:status"
}

/** The Active source card: the source that returned the last bytes (kind, remote or path, commit, commit time, read time). */
@Composable
fun ActiveSourceCard(last: JSONObject?, modifier: Modifier = Modifier) {
    val p = LocalKitPalette.current
    val a = remember(last?.toString()) { VaultSource.active(last, VaultSource.declared(ConnectWays.raw())) }
    KitCard(modifier.testTag(VaultSourceTags.ACTIVE)) {
        Text("Active source", color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
        if (a == null) {
            Text("nothing read yet: Fetch now reads the selected source", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
            return@KitCard
        }
        @Composable fun line(id: String, label: String, value: String) =
            Text("$label · $value", color = p.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(VaultSourceTags.row(id)))
        line("kind", "Kind", a.kindLabel + if (a.ok) "" else " (last read failed)")
        line("where", "Remote or path", a.where)
        line("commit", "Commit", a.commit)
        line("commit_time", "Commit time", a.commitTime.let { if (it == "—") it else KitDates.relative(it) })
        line("read", "Read", a.readAt.let { if (it == "—") it else KitDates.relative(it) })
    }
}

/**
 * Connect ▸ Vault source (top level of Connect, #2080): the source selector with every declared option always visible, the Active
 * source card, the folder picker and Fetch now.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultSourcePage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalKitPalette.current
    var tick by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(Said(KitState.IDLE, "")) }
    val decls = remember { VaultSource.declared(ConnectWays.raw()) }
    val driveDecl = decls.firstOrNull { it.kind == VaultSource.DRIVE_MOUNT }
    val extDecl = decls.firstOrNull { it.kind == VaultSource.EXTERNAL_DRIVE }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { VaultSource.pickTree(ctx, uri); tick++ }
    }
    val extPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { VaultSource.pickTree(ctx, uri, VaultSource.EXTERNAL_DRIVE); tick++ }
    }
    fun run(block: () -> ConnectWays.Outcome) {
        status = Said(KitState.BUSY, "working")
        scope.launch {
            val o = withContext(Dispatchers.IO) { runCatching(block).getOrElse { ConnectWays.Outcome(false, it.javaClass.simpleName) } }
            status = Said(if (o.ok) KitState.OK else KitState.BAD, said(o.line).text); tick++
        }
    }
    val options = remember(tick) {
        val creds = DeviceVault(ctx).credentials()
        VaultSource.options(decls, VaultSource.selected(ctx), ConnectWays.decl().firstUsable() != null,
            creds.keys().asSequence().any { creds.optBoolean(it) }, VaultSource.driveState(ctx, driveDecl), VaultSource.driveState(ctx, extDecl))
    }
    val last = remember(tick) { ConnectWays.lastFetch(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag(VaultSourceTags.PAGE),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (status.text.isNotBlank()) KitStatusBanner(status.text, status.state, tag = VaultSourceTags.STATUS)
        ActiveSourceCard(last)
        // #2140 what of the private vault this device and user are exposed to, before the two ways to get the repos
        VaultExposureCard()
        KitSectionHeader("Vault source", "where Fetch now reads the vault from", eyebrow = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in options) KitSelectableTile(o.label, o.note, o.selected, {
                if (o.available) { VaultSource.select(ctx, o.kind); tick++ } else status = Said(KitState.WARN, o.note)
            }, Modifier.widthIn(max = 320.dp).testTag(VaultSourceTags.option(o.kind)))
        }
        if (driveDecl != null) {
            KitCard {
                Text("Drive folder", color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(driveDecl.hint, color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
                val pickedName = remember(tick) { VaultSource.picked(ctx)?.second }
                Text(pickedName?.let { "picked: $it" } ?: "no folder picked yet", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
                KitActionBar(listOf(KitAction("Pick folder", VaultSourceTags.PICK) { picker.launch(null) }))
                val mounts = remember(tick) { VaultSource.mountChoices(ctx) }
                val path = remember(tick) { (com.diegonmarcos.superapp.settings.AccountVault(ctx).connection(VaultSource.K_PATH) as? String).orEmpty() }
                if (mounts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, mp) in mounts) KitSelectableTile(name, mp, path == mp, { VaultSource.pickPath(ctx, mp); tick++ },
                        Modifier.widthIn(max = 320.dp).testTag(VaultSourceTags.mount(name)))
                }
            }
        }
        if (extDecl != null) {
            KitCard {
                Text("External drive folder", color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(extDecl.hint, color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
                val extPicked = remember(tick) { VaultSource.picked(ctx, VaultSource.EXTERNAL_DRIVE)?.second }
                val extState = remember(tick) { VaultSource.driveState(ctx, extDecl) }
                Text(when { extPicked == null -> "no folder picked yet"; extState == VaultSource.DriveState.NOT_CONNECTED -> "picked: $extPicked (drive not connected)"; else -> "picked: $extPicked" },
                    color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
                KitActionBar(listOf(KitAction("Pick folder on the drive", "source:ext:pick-page") { extPicker.launch(null) }))
            }
        }
        KitActionBar(listOf(KitAction("Fetch now", VaultSourceTags.FETCH) { run { ConnectWays.fetchNow(ctx) } }))
    }
}

/** #2153 the scan of the picked folder of [kind] (Cloud Drive or an external drive): null while nothing is picked, the drive is not connected or the scan runs, else the repos found in it (read off the main thread). */
@Composable
fun rememberDriveScan(tick: Int, kind: String = VaultSource.DRIVE_MOUNT): List<VaultSource.RepoFound>? {
    val ctx = LocalContext.current
    var found by remember { mutableStateOf<List<VaultSource.RepoFound>?>(null) }
    LaunchedEffect(tick, kind) {
        found = withContext(Dispatchers.IO) {
            VaultSource.picked(ctx, kind)?.takeIf { it.first.reachable() }?.let { runCatching { VaultSource.scan(it.first) }.getOrDefault(emptyList()) }
        }
    }
    return found
}

/** #2153 one row per repo of a Cloud Drive scan: its folder, the commit it is at, when it was last synced; [limit] rows, then a line naming the rest. */
@Composable
fun RepoFoundRows(found: List<VaultSource.RepoFound>, limit: Int = Int.MAX_VALUE, tagPrefix: String = "source:found:") {
    for (r in found.take(limit)) Tile(r.name, tag = tagPrefix + r.name,
        secondary = "commit " + r.commit.take(10).ifBlank { "-" } + " · synced " + r.syncedAt.let { if (it.isBlank()) "-" else KitDates.relative(it) })
    if (found.size > limit) Tile("and ${found.size - limit} more", tag = tagPrefix + "more", secondary = "all of them are listed in Repos")
}
