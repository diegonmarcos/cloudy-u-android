package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.cloudlib.auth.ProviderStatus
import com.diegonmarcos.superapp.profile.AuthProviderLog
import com.diegonmarcos.superapp.profile.DeviceVault
import com.diegonmarcos.superapp.profile.ForgeClient
import com.diegonmarcos.superapp.profile.LiveProviders
import com.diegonmarcos.superapp.profile.ProfileIdentity
import com.diegonmarcos.superapp.profile.measureProviders
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2153 round 2: Cloud Me > Profile > Connect and Repos run on ONE scan. Nobody picks a folder: Cloud Drive (the app that owns storage) is asked over the constellation
 * IPC door (RepoWorkspaceClient.listRepos: every repo on the store, the emulated shared storage and every attached drive; remoteOf: whose git remote it is), and each forge
 * the stored credentials reach is asked for who it is and which repos it lists. Everything the tabs and the IPC routes show derives from [Result]: a provider's status is the
 * real result of its last call, its IDs are what that call returned (a provider may hold several), a repo names the provider that found it and the ID in that provider.
 * Pure rules (visibility, merge, status) are in this object and JVM-tested; [scan] is the one blocking function that talks to the door, the forges and the probes.
 */
object ProfileScan {
    enum class Status(val wire: String) { CONNECTED("connected"), NOT_CONNECTED("not_connected"), ERROR("error") }
    enum class Visibility(val wire: String, val label: String) { PUBLIC("public", "Public"), PRIVATE("private", "Private"), LOCAL("local", "Local only") }

    /** One provider of the Connect list. [kind] is `repo` (found repos through Cloud Drive's IPC scan), `forge` (a git host) or `identity` (a sign-in provider). */
    data class Provider(
        val id: String, val kind: String, val label: String, val tag: String, val status: Status, val reason: String,
        val ids: List<String>, val actions: List<String>, val detail: String, val family: String = id,
    )

    /** What Cloud Drive's door answered for one repo folder, with its git remote. */
    data class DoorRepo(val info: RepoWorkspace.RepoInfo, val remote: RepoWorkspace.Remote?)

    /** What one forge answered: whether a credential is filed, the login, the repos, or the reason the call failed ("" = it worked). */
    data class ForgeResult(val id: String, val label: String, val host: String, val hasToken: Boolean, val login: String, val repos: List<ForgeClient.OwnRepo>, val error: String)

    /** Where a repo was found: the provider and the ID inside that provider. */
    data class Source(val providerId: String, val providerLabel: String, val accountId: String)

    /** One repo of the Repos tab, merged by name over every provider that found it. */
    data class RepoEntry(
        val name: String, val sources: List<Source>, val visibility: Visibility, val branch: String, val commit: String, val state: String,
        val onPhone: Boolean, val inDoor: Boolean, val keysHeld: Boolean, val path: String, val volume: String, val remoteText: String,
    )

    data class Result(val asOf: String, val providers: List<Provider>, val repos: List<RepoEntry>, val forgeNotes: List<String>)

    const val CLOUD_DRIVE = "cloud-drive"
    const val EXTERNAL_DRIVE = "external-drive"

    /** Cloud Drive's own store is "Cloud Drive"; removable storage (USB, OTG, SD card) AND the emulated shared storage (/storage/emulated) are the "External drive". */
    fun driveProviderOf(volume: String): String = if (volume == RepoWorkspace.VOLUME_STORE) CLOUD_DRIVE else EXTERNAL_DRIVE

    fun volumeLabel(volume: String): String = when (volume) {
        RepoWorkspace.VOLUME_STORE -> "Cloud Drive store"
        RepoWorkspace.VOLUME_EMULATED -> "shared storage"
        RepoWorkspace.VOLUME_EXTERNAL -> "removable drive"
        else -> volume
    }

    /** "owner@host" for a remote, the ID a repo found on a drive carries; "local only" when it has no remote. */
    fun remoteId(r: RepoWorkspace.Remote?): String = r?.let { "${it.owner}@${it.host}" } ?: "local only"

    /** Pure: the Cloud Drive or External drive row. [answering] false = the door did not answer (Cloud Drive absent, too old or not bound). */
    fun driveProvider(id: String, installed: Boolean, answering: Boolean, repos: List<DoorRepo>): Provider {
        val label = if (id == CLOUD_DRIVE) "Cloud Drive" else "External drive"
        val tag = if (id == EXTERNAL_DRIVE) "removable + shared storage" else ""
        val where = if (id == CLOUD_DRIVE) "the Cloud Drive store" else "removable drives and the shared storage"
        val owners = repos.mapNotNull { it.remote?.let { r -> "${r.owner}@${r.host}" } }.distinct()
        return when {
            !installed -> Provider(id, "repo", label, tag, Status.ERROR, "Cloud Drive is not installed", emptyList(), listOf("Scan"), "")
            !answering -> Provider(id, "repo", label, tag, Status.ERROR, "Cloud Drive is not answering over IPC", emptyList(), listOf("Scan"), "")
            repos.isEmpty() -> Provider(id, "repo", label, tag, Status.NOT_CONNECTED, "Cloud Drive found no repo on $where", emptyList(), listOf("Scan"), "")
            else -> Provider(id, "repo", label, tag, Status.CONNECTED, "${repos.size} repos found on $where", owners.ifEmpty { listOf("local only") }, listOf("Re-scan"), "")
        }
    }

    /** Pure: a forge row from what the forge answered. A provider that listed repos is connected, whatever a separate probe said. */
    fun forgeProvider(f: ForgeResult): Provider {
        val acts = if (f.hasToken) listOf("Re-check", "Add account") else listOf("Sign in")
        return when {
            !f.hasToken -> Provider(f.id, "forge", f.label, "", Status.NOT_CONNECTED, "no token filed", emptyList(), acts, "connect-signin-way")
            f.error.isNotBlank() -> Provider(f.id, "forge", f.label, "", Status.ERROR, f.error, listOfNotNull(f.login.takeIf { it.isNotBlank() }), acts, "connect-signin-way")
            else -> Provider(f.id, "forge", f.label, "", Status.CONNECTED, "${f.repos.size} repos listed", listOfNotNull(f.login.takeIf { it.isNotBlank() }), acts, "connect-signin-way")
        }
    }

    /** The sign-in providers measured live (Cloudflare One, Cloud-Authelia, Google). */
    fun identityProvider(id: String, family: String, label: String, tag: String, row: ProviderStatus.Row?, ids: List<String>, multi: Boolean): Provider {
        val acts = fun(connected: Boolean): List<String> = if (!connected) listOf("Sign in") else if (multi) listOf("Re-check", "Add account") else listOf("Re-check")
        if (row == null) return Provider(id, "identity", label, tag, Status.ERROR, "this build declares no $label sign-in", ids, listOf("Sign in"), "connect-signin-provider", family)
        return when (row.state) {
            ProviderStatus.State.SIGNED_IN -> Provider(id, "identity", label, tag, Status.CONNECTED, row.detail, ids, acts(true), "connect-signin-provider", family)
            ProviderStatus.State.SIGNED_OUT -> Provider(id, "identity", label, tag, Status.NOT_CONNECTED, row.detail, ids, acts(false), "connect-signin-provider", family)
            ProviderStatus.State.UNREACHABLE -> Provider(id, "identity", label, tag, Status.ERROR, "probe of the sign-in endpoint failed: " + row.detail, ids, acts(ids.isNotEmpty()), "connect-signin-provider", family)
            else -> Provider(id, "identity", label, tag, Status.ERROR, row.detail, ids, acts(ids.isNotEmpty()), "connect-signin-provider", family)
        }
    }

    /**
     * Pure: a repo's visibility. A repo a forge lists carries that forge's own flag. A repo found on a drive takes it from its remote: the forge that owns the remote lists
     * it (public or private), else the remote names a host we cannot see it on (private as far as these credentials know), and no remote at all is local only.
     */
    fun visibilityOf(remote: RepoWorkspace.Remote?, forgeRepo: ForgeClient.OwnRepo?): Visibility = when {
        forgeRepo != null -> if (forgeRepo.isPrivate) Visibility.PRIVATE else Visibility.PUBLIC
        remote == null -> Visibility.LOCAL
        else -> Visibility.PRIVATE
    }

    /** Pure: the repos every provider found, merged by name; each says which provider found it and the ID in that provider. On this phone first, then by name. */
    fun mergeRepos(door: List<DoorRepo>, held: List<RepoWorkspace.HeldRepo>, forges: List<ForgeResult>): List<RepoEntry> {
        val names = LinkedHashSet<String>()
        door.forEach { names += it.info.name }; held.forEach { names += it.name }; forges.forEach { f -> f.repos.forEach { names += it.name } }
        return names.map { n ->
            val d = door.firstOrNull { it.info.name == n }
            val h = held.firstOrNull { it.name == n }
            val sources = ArrayList<Source>()
            if (d != null) { val pid = driveProviderOf(d.info.volume); sources += Source(pid, if (pid == CLOUD_DRIVE) "Cloud Drive" else "External drive", remoteId(d.remote)) }
            val listed = forges.mapNotNull { f -> f.repos.firstOrNull { it.name == n }?.let { f to it } }
            listed.forEach { (f, r) -> sources += Source(f.id, f.label, r.owner.ifBlank { f.login }) }
            val forgeRepo = listed.firstOrNull { (f, r) -> d?.remote == null || (d.remote.host.equals(f.host, true) && d.remote.owner.equals(r.owner, true)) }?.second
            val vis = visibilityOf(d?.remote, forgeRepo)
            RepoEntry(n, sources, vis, d?.info?.branch.orEmpty().ifBlank { listed.firstOrNull()?.second?.branch.orEmpty() }, "", d?.info?.state.orEmpty(),
                onPhone = d != null || h?.cloned == true, inDoor = d != null, keysHeld = h?.keys == true, path = d?.info?.path.orEmpty(), volume = d?.info?.volume.orEmpty(),
                remoteText = d?.remote?.let { "${it.host}/${it.owner}/${it.name}" }.orEmpty())
        }.sortedWith(compareBy({ !it.onPhone }, { it.name }))
    }

    /** The repos of [repos] under [v], in order. */
    fun section(repos: List<RepoEntry>, v: Visibility): List<RepoEntry> = repos.filter { it.visibility == v }

    // ---- the blocking scan -------------------------------------------------------------------------------------------------------------------

    /** Blocking: asks Cloud Drive over IPC, every forge, and every sign-in family; records the identities they proved (names only). */
    fun scan(ctx: Context, live: LiveProviders = measureProviders(ctx), now: String = java.time.Instant.now().toString()): Result {
        val client = RepoWorkspaceClient(ctx)
        val installed = client.isServingAppInstalled()
        val rows = if (installed) runCatching { client.listRepos() }.getOrDefault(emptyList()) else emptyList()
        val answering = installed && (rows.isNotEmpty() || client.isConnected())
        val door = rows.take(300).map { DoorRepo(it, runCatching { client.remoteOf(it.path) }.getOrNull()) }
        val held = runCatching { client.heldRepos() }.getOrDefault(emptyList())
        val vault = DeviceVault(ctx)
        val forges = vault.decl.forges.map { f ->
            val c = vault.client(f.id)
            val label = if (f.id == "github") "GitHub" else if (f.id == "gitea") "Gitea" else f.id.replaceFirstChar { it.uppercase() }
            val host = runCatching { java.net.URI(f.api).host }.getOrNull().orEmpty().removePrefix("api.").ifBlank { f.id }
            val has = runCatching { (vault.credentials().optBoolean(f.id, false)) }.getOrDefault(false)
            if (c == null || !has) ForgeResult(f.id, label, host, false, "", emptyList(), "")
            else {
                val who = c.whoAmI(); val list = c.ownRepos()
                val whoOk = when (who) { is ForgeClient.Result.Ok -> who.value; else -> "" }
                val repos = when (list) { is ForgeClient.Result.Ok -> list.value; else -> emptyList() }
                val err = when { list is ForgeClient.Result.Failed -> list.reason; who is ForgeClient.Result.Failed && repos.isEmpty() -> who.reason; else -> "" }
                // the login the forge named; if only the listing answered, the owner most of those repos carry
                val login = whoOk.ifBlank { repos.groupingBy { it.owner }.eachCount().maxByOrNull { it.value }?.key.orEmpty() }
                ForgeResult(f.id, label, host, true, login, repos, err)
            }
        }
        val log = AuthProviderLog(ctx)
        // identities derive from whatever produced the repos
        // (a Cloud Drive that did not answer proves nothing and forgets nothing)
        if (answering) for (kind in listOf(com.diegonmarcos.superapp.profile.VaultSource.DRIVE_MOUNT, com.diegonmarcos.superapp.profile.VaultSource.EXTERNAL_DRIVE)) {
            val pid = if (kind == com.diegonmarcos.superapp.profile.VaultSource.DRIVE_MOUNT) CLOUD_DRIVE else EXTERNAL_DRIVE
            ProfileIdentity.recordOwners(log, kind, door.filter { driveProviderOf(it.info.volume) == pid }.mapNotNull { it.remote?.owner }, "", now)
        }
        for (f in forges) {
            if (f.login.isNotBlank() && f.error.isBlank()) log.replace(f.id, listOf(f.login), "${f.label} listed ${f.repos.size} repos for ${f.login}", now)
        }
        val drives = listOf(CLOUD_DRIVE, EXTERNAL_DRIVE).map { id -> driveProvider(id, installed, answering, door.filter { driveProviderOf(it.info.volume) == id }) }
        val idp = listOf(
            identityProvider("cloudflare", "cloudflare", "Cloudflare One", "primary", live.rows["cloudflare"], live.ids("cloudflare"), false),
            identityProvider("cloud-authelia", "authelia", "Cloud-Authelia", "fallback", live.rows["authelia"], live.ids("authelia"), true),
        )
        val gg = identityProvider("google", "google", "Google", "", live.rows["google"], live.ids("google"), true)
        val order = drives + idp + forges.map { forgeProvider(it) } + gg
        return Result(now, order, mergeRepos(door, held, forges), forges.filter { it.hasToken && it.error.isNotBlank() }.map { "${it.label}: ${it.error}" })
    }

    // ---- JSON: the cache and the IPC contract (docs/ProfileIpc.md) ------------------------------------------------------------------------

    fun providerJson(p: Provider): JSONObject = JSONObject().put("provider", p.id).put("kind", p.kind).put("label", p.label).put("tag", p.tag).put("status", p.status.wire)
        .put("reason", p.reason).put("ids", JSONArray(p.ids)).put("actions", JSONArray(p.actions))

    /** The `profile.connect.state` answer: the proofs (every ID per provider) and the providers with status, reason, IDs and actions. */
    fun stateJson(r: Result, card: ProfileIdentity.Card): JSONObject {
        val identities = JSONArray()
        card.proofs.forEach { p ->
            identities.put(JSONObject().put("provider", p.family).put("id", p.identity).put("label", p.identity + " via " + ProfileIdentity.label(p.family))
                .put("provedBy", ProfileIdentity.label(p.family)).put("evidence", p.evidence))
        }
        return JSONObject().put("asOf", r.asOf).put("identities", identities).put("providers", JSONArray(r.providers.map { providerJson(it) }))
    }

    fun toCache(r: Result): String = JSONObject().put("asOf", r.asOf).put("providers", JSONArray(r.providers.map { providerJson(it) })).put("notes", JSONArray(r.forgeNotes)).toString()

    private const val PREFS = "profile_scan"

    @Volatile private var last: Result? = null

    /** The last scan of this process (null before the first one). */
    fun lastResult(): Result? = last

    /** Blocking: a fresh scan, remembered for the cache-first routes. */
    fun refresh(ctx: Context): Result = scan(ctx).also { last = it; runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("cache", toCache(it)).apply() } }

    /** The cached state JSON (provider rows with asOf) when a scan ever ran, else null. */
    fun cached(ctx: Context): JSONObject? = runCatching { JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cache", null) ?: return null) }.getOrNull()
}
