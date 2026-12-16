package com.diegonmarcos.superapp.profile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudaccount.hub.Providers
import com.diegonmarcos.cloudlib.auth.ProviderStatus
import com.diegonmarcos.cloudlib.auth.ProviderStatus.State
import com.diegonmarcos.cloudlib.auth.SignIn
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import com.diegonmarcos.superapp.uikit.KitDates
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #2153 Cloud Me > Profile > Connect: ONE list of providers (the old Providers and Sign-in providers pages merged). A row is a status dot, the name with a
 * tag (primary, fallback, pendrive), the live status line, one action button and a chevron that opens the provider's detail view. The two drives come
 * first: Cloud Drive and the External drive read the secrets file from the folder the owner picked (VaultSource.DRIVE_MOUNT / EXTERNAL_DRIVE,
 * ConnectWays.fetchDrive): no forge and no sign-in, and a successful read is the proof the identity card shows. Every other row is a provider of Providers.kt.
 */
data class ProviderEntry(
    val id: String,
    val label: String,
    val tag: String = "",
    /** true: its state is measured live (a probe, a recorded sign-in); false: its state is what the vault holds for it. */
    val live: Boolean = false,
    val caption: String = "",
    /** the detail view its chevron opens (a declared id of the section's details). */
    val detail: String = "",
)

private tailrec fun Context.activityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activityOrNull()
    else -> null
}

private fun vpnOn(ctx: Context): Boolean = runCatching {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}.getOrDefault(false)

private fun browse(ctx: Context, url: String): Boolean = runCatching {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    val a = ctx.activityOrNull()
    if (a != null) a.startActivity(i) else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

/** The Providers.kt id of an entry to the family of libs:auth (`cloud-authelia` is the family `authelia`). */
private fun familyOf(id: String) = if (id == "cloud-authelia") "authelia" else id

/** Pure: a live row's state as the dot shows it. */
internal fun dotOf(s: State): KitState = when (s) {
    State.SIGNED_IN -> KitState.OK
    State.SIGNED_OUT -> KitState.IDLE
    State.UNREACHABLE -> KitState.BAD
    State.DISABLED, State.NOT_CONFIGURED -> KitState.WARN
}

/** Pure: the status line of a drive row, from the facts (the folder name, the repos the scan found, the time of the last read). */
internal fun driveLine(state: VaultSource.DriveState, folder: String?, found: Int?, readAt: String, repoDir: String): String = when (state) {
    VaultSource.DriveState.NO_FOLDER -> "no folder picked · pick the folder that holds the repos"
    VaultSource.DriveState.NOT_CONNECTED -> "drive not connected · plug it in and Scan, or pick the folder again (open ›)"
    VaultSource.DriveState.NO_REPO -> "folder ${folder.orEmpty()} has no $repoDir folder in it"
    VaultSource.DriveState.READABLE -> "folder ${folder.orEmpty()} · " + (found?.let { "$it repos found" } ?: "scanning") +
        " · " + (if (readAt.isBlank()) "not read yet" else "read " + KitDates.relative(readAt))
}

@Composable
fun ProviderListRows(entries: List<ProviderEntry>, onOpen: (String) -> Unit, onChanged: () -> Unit = {}, tick: Int = 0) {
    val ctx = LocalContext.current
    var own by remember { mutableIntStateOf(0) }
    val t = own + tick
    val providers = remember { SignIn.providers }
    val families = remember { ProviderStatus.families(providers) }
    val probes = remember { mutableStateMapOf<String, ProviderStatus.Probe>() }
    val log = remember { AuthProviderLog(ctx) }
    val signals = ProviderStatus.Signals(
        autheliaBearer = remember(t) { runCatching { ConfigsPrefs(ctx).autheliaToken.isNotBlank() }.getOrDefault(false) },
        signedIn = remember(t) { log.all(families.keys) },
        probes = probes.toMap(),
        vpnActive = remember(t) { vpnOn(ctx) },
    )
    LaunchedEffect(t) {
        probes.clear()
        probes.putAll(withContext(Dispatchers.IO) { families.mapValues { (_, ways) -> ProviderStatus.probe(ways.first().probeUrl) } })
    }
    val live = ProviderStatus.rows(providers, signals).associateBy { it.family }
    val stored = remember(t) {
        runCatching { Providers.secrets(AccountVault(ctx).connections()) }.getOrDefault(emptyMap()).entries.associate { it.key.id to it.value.size }
    }
    var said by remember { mutableStateOf("") }
    val changed = { own++; onChanged() }
    Column(Modifier.testTag("profile:providers")) {
        for (e in entries) when (e.id) {
            "cloud-drive" -> FolderProviderRow(e, VaultSource.DRIVE_MOUNT, t, onOpen, changed)
            "external-drive" -> FolderProviderRow(e, VaultSource.EXTERNAL_DRIVE, t, onOpen, changed)
            else -> {
                val fam = familyOf(e.id)
                val row = live[fam]
                val n = stored[e.id] ?: 0
                val open = { onOpen(e.detail) }
                val tag = "profile:provider:${e.id}"
                if (e.live && row != null) {
                    val identity = log.get(fam)
                    val first = row.ways.first()
                    val line = row.detail + (if (n > 0) " · $n stored" else "")
                    when {
                        identity.isNotBlank() -> ProfileRow(e.label, line, dotOf(row.state), tag, label = e.tag, action = "Sign out", onAction = { log.forget(fam); changed() }, onOpen = { onOpen(e.detail + ":" + fam) })
                        row.state == State.SIGNED_IN -> ProfileRow(e.label, line, dotOf(row.state), tag, label = e.tag, action = "Re-check", onAction = { changed() }, onOpen = { onOpen(e.detail + ":" + fam) })
                        fam == "google" || fam == "github" || fam == "cloudflare" -> ProfileRow(e.label, line, dotOf(row.state), tag, label = e.tag, action = "Sign in",
                            actionEnabled = (if (fam == "cloudflare") first.configured else first.startUrl.isNotBlank()),
                            onAction = { said = if (browse(ctx, first.startUrl.ifBlank { first.loginUrl })) "${e.label} sign-in opened in the browser; finish there, then Re-check." else "no browser can open the sign-in page" },
                            onOpen = { onOpen(e.detail + ":" + fam) })
                        else -> ProfileRow(e.label, line, dotOf(row.state), tag, label = e.tag, action = "Sign in", onAction = { onOpen(e.detail + ":" + fam) }, onOpen = { onOpen(e.detail + ":" + fam) })
                    }
                } else {
                    // no live probe: the state is what the vault holds for this provider
                    val line = if (n > 0) "$n credential" + (if (n == 1) "" else "s") + " in the vault" + (if (e.caption.isNotBlank()) " · " + e.caption else "") else e.caption.ifBlank { "nothing stored for it yet" }
                    ProfileRow(e.label, line, if (n > 0) KitState.OK else KitState.IDLE, tag, label = e.tag, action = if (e.id == "other") "Open" else if (n > 0) "Re-check" else "Add",
                        onAction = { if (n > 0 && e.id != "other") changed() else open() }, onOpen = open)
                }
            }
        }
        if (said.isNotBlank()) Text(said, color = LocalKitPalette.current.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("profile:providers:said"))
    }
}

/** One of the two folder providers: Cloud Drive or the External drive. Scan = read the secrets file from the picked folder (records the identity proof). */
@Composable
private fun FolderProviderRow(e: ProviderEntry, kind: String, tick: Int, onOpen: (String) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val decl = remember(kind) { VaultSource.declared(ConnectWays.raw()).firstOrNull { it.kind == kind } }
    var own by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf(VaultSource.DriveState.NO_FOLDER) }
    var readAt by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val found = rememberDriveScan(tick + own, kind)
    LaunchedEffect(tick, own) {
        withContext(Dispatchers.IO) {
            folder = runCatching { VaultSource.picked(ctx, kind)?.second }.getOrNull()
            state = runCatching { VaultSource.driveState(ctx, decl) }.getOrDefault(VaultSource.DriveState.NO_FOLDER)
            val last = ConnectWays.lastFetch(ctx)
            readAt = if (last?.optString("source") == kind) last.optString("at") else ""
            failed = last?.optString("source") == kind && !last.optBoolean("ok", false)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { VaultSource.pickTree(ctx, uri, kind); own++; onChanged() }
    }
    val tag = "profile:provider:${e.id}"
    if (decl == null) {
        ProfileRow(e.label, "this build declares no $kind source (ui.account.vault.sources)", KitState.WARN, tag, label = e.tag, onOpen = { onOpen(e.detail) })
        return
    }
    val dot = when (state) {
        VaultSource.DriveState.NO_FOLDER -> KitState.IDLE
        VaultSource.DriveState.NOT_CONNECTED -> KitState.BAD
        VaultSource.DriveState.NO_REPO -> KitState.WARN
        VaultSource.DriveState.READABLE -> if (failed) KitState.WARN else KitState.OK
    }
    ProfileRow(e.label, driveLine(state, folder, found?.size, readAt, decl.repoDir) + (if (failed && state == VaultSource.DriveState.READABLE) " · last read failed" else ""), dot, tag,
        label = e.tag, action = if (state == VaultSource.DriveState.NO_FOLDER) "Pick folder" else "Scan", actionEnabled = !busy,
        onAction = {
            if (state == VaultSource.DriveState.NO_FOLDER) picker.launch(null)
            else scope.launch {
                busy = true
                withContext(Dispatchers.IO) {
                    val o = runCatching { ConnectWays.fetchDrive(ctx, kind) }.getOrElse { ConnectWays.Outcome(false, "✗ " + it.javaClass.simpleName) }
                    if (o.ok) runCatching { VaultSource.select(ctx, kind) }
                }
                busy = false; own++; onChanged()
            }
        }, onOpen = { onOpen(e.detail) })
}
