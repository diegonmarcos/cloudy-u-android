package com.diegonmarcos.superapp.profile

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudlib.auth.SignIn
import com.diegonmarcos.cloudlib.auth.UserRegistry
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitActionBar
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitChip
import com.diegonmarcos.superapp.uikit.KitDates
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2153 Cloud Me > Profile > Connect, the identity card ("who am I"): the primary identity of the owner, WHICH source proved it and when, the evidence
 * (for a drive the owner of the repo folder's own `.git` remote and the commit read; for a sign-in the identity that provider proved) and every other
 * identity proved on this phone, per provider family.
 *
 * The facts are [AuthProviderLog] (one identity per provider family, plus the time it was recorded). A successful drive read records its proof under the
 * family [FAMILY_DRIVE] or [FAMILY_EXTERNAL] ([recordDrive]); a failed read, or a drive that is not connected, records nothing and counts for nothing
 * ([card] drops a drive whose folder is unreadable NOW, so an unplugged pendrive never leaves a stale "proved"). Names, emails, a short commit and a
 * time only: never a token, never a credential.
 */
object ProfileIdentity {
    const val FAMILY_DRIVE = "drive"
    const val FAMILY_EXTERNAL = "external-drive"

    /** The families that are a folder read, in precedence order. */
    val DRIVE_FAMILIES = listOf(FAMILY_DRIVE, FAMILY_EXTERNAL)

    fun familyOf(kind: String) = if (kind == VaultSource.EXTERNAL_DRIVE) FAMILY_EXTERNAL else FAMILY_DRIVE
    fun kindOf(family: String) = if (family == FAMILY_EXTERNAL) VaultSource.EXTERNAL_DRIVE else VaultSource.DRIVE_MOUNT

    /** Precedence when two proofs carry no time: the folder reads first, then the sign-ins, primary provider first. */
    private val ORDER = listOf(FAMILY_DRIVE, FAMILY_EXTERNAL, "cloudflare", "authelia", "github", "gitea", "google")

    private val LABELS = mapOf(
        FAMILY_DRIVE to "Cloud Drive", FAMILY_EXTERNAL to "External drive", "cloudflare" to "Cloudflare One", "authelia" to "Authelia",
        "github" to "GitHub", "gitea" to "Gitea", "google" to "Google",
    )

    fun label(family: String): String = LABELS[family] ?: family.replaceFirstChar { it.uppercase() }

    /** What a drive read proved: the identity of the bundle, the owner of the folder's own git remote and the commit read (10 characters). */
    data class DriveProof(val who: String, val owner: String, val commit: String) {
        fun encode(): String = JSONObject().put("who", who).put("owner", owner).put("commit", commit.take(10)).toString()
        companion object {
            fun decode(s: String): DriveProof? = runCatching {
                val o = JSONObject(s); DriveProof(o.optString("who"), o.optString("owner"), o.optString("commit"))
            }.getOrNull()?.takeIf { it.who.isNotBlank() || it.owner.isNotBlank() }
        }
    }

    /**
     * A successful read of the picked folder of [kind]: records who it proved. [who] is the primary identity the bundle landed (blank when it names none);
     * the repo owner comes from the head the read returned. Returns false, recording nothing, when the read failed or proved no name at all.
     */
    fun recordDrive(log: AuthProviderLog, kind: String, who: String, head: VaultSource.SourceHead, now: String = java.time.Instant.now().toString()): Boolean {
        val proof = DriveProof(who.trim(), head.owner.trim(), head.commit)
        if (proof.who.isBlank() && proof.owner.isBlank()) return false
        log.record(familyOf(kind), proof.encode(), now)
        return true
    }

    /** [recordDrive] for a [VaultSource.Read]: only an Ok read proves anything. */
    fun proveFromRead(log: AuthProviderLog, kind: String, read: VaultSource.Read, who: String, now: String = java.time.Instant.now().toString()): Boolean =
        (read as? VaultSource.Read.Ok)?.let { recordDrive(log, kind, who, it.head, now) } ?: false

    /** One identity the card shows: [family], what it proved and when. */
    data class Proof(val family: String, val identity: String, val at: String, val evidence: String)

    /** The card: [proved] false means nobody has identified this phone (every other field is then only what is merely claimed). */
    data class Card(
        val proved: Boolean,
        val you: String,
        val name: String,
        val provedBy: String,
        val provedAt: String,
        val evidence: String,
        val alsoKnownAs: List<String>,
    ) {
        /** "Cloud Drive · today"-style one line for the Repos and Sync "You" row. */
        fun youLine(): String = if (!proved) "not identified yet" else you.ifBlank { "identified" } + " · via " + provedBy
    }

    /**
     * Pure: the card from the facts.
     * [claimed] is the primary identity the registry holds (email, name), [identities] the AuthProviderLog identity per family, [times] its time per family,
     * [reachable] whether each drive family's folder can be read right now (a drive family missing from it counts as not reachable).
     */
    fun card(claimed: Pair<String, String>, identities: Map<String, String>, times: Map<String, String>, reachable: Map<String, Boolean>): Card {
        val proofs = identities.mapNotNull { (family, raw) ->
            if (family in DRIVE_FAMILIES) {
                if (reachable[family] != true) return@mapNotNull null
                val d = DriveProof.decode(raw) ?: return@mapNotNull null
                Proof(family, listOf(d.who, d.owner).filter { it.isNotBlank() }.distinct().joinToString(" · "), times[family].orEmpty(),
                    listOfNotNull(d.owner.takeIf { it.isNotBlank() }?.let { "repo owner $it" }, d.commit.takeIf { it.isNotBlank() }?.let { "read at $it" }).joinToString(" · "))
            } else Proof(family, raw, times[family].orEmpty(), "${label(family)} proved $raw")
        }.sortedWith(compareByDescending<Proof> { it.at }.thenBy { ORDER.indexOf(it.family).let { i -> if (i < 0) ORDER.size else i } })
        val (email, name) = claimed
        val first = proofs.firstOrNull()
            ?: return Card(false, email, name, "", "", "", emptyList())
        val you = email.ifBlank { (identities[first.family]?.let { DriveProof.decode(it)?.who } ?: first.identity).ifBlank { first.identity } }
        return Card(true, you, name, label(first.family), first.at, first.evidence,
            proofs.drop(1).map { label(it.family) + " · " + it.identity })
    }

    /** Blocking (IO): the card of this phone: the registry's primary identity, the log, and whether each drive folder is readable now. */
    fun load(ctx: Context): Card {
        val log = AuthProviderLog(ctx)
        val families = SignIn.providers.map { it.familyId }.distinct() + DRIVE_FAMILIES
        val ids = log.all(families)
        val times = ids.keys.associateWith { log.at(it) }
        val reach = DRIVE_FAMILIES.associateWith { f -> runCatching { VaultSource.picked(ctx, kindOf(f))?.first?.reachable() == true }.getOrDefault(false) }
        val primary = UserRegistry.Current.registry
        return card((primary?.primaryIdentity?.email.orEmpty()) to primary?.name.orEmpty(), ids, times, reach)
    }
}

/** The "You" line at the head of the Repos and Sync tabs: who this phone is proved to be, or the plain statement that nobody is. */
@Composable
fun YouLine(modifier: Modifier = Modifier, tick: Int = 0) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    var card by remember { mutableStateOf<ProfileIdentity.Card?>(null) }
    LaunchedEffect(tick) { card = withContext(Dispatchers.IO) { runCatching { ProfileIdentity.load(ctx) }.getOrNull() } }
    val c = card
    Row(modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(p.surface).padding(horizontal = 12.dp, vertical = 8.dp).testTag("profile:you"),
        verticalAlignment = Alignment.CenterVertically) {
        Text("You: ", color = p.textSecondary, fontSize = 13.sp)
        Text(when { c == null -> "checking"; c.proved -> c.you.ifBlank { "identified" }; else -> "not identified yet" }, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (c != null) Text(if (c.proved) " · via " + c.provedBy else " · open Connect and pick a provider", color = p.textSecondary, fontSize = 13.sp)
    }
}

/**
 * The identity card at the head of Connect. Not identified: it says so plainly and offers the one action that fixes it (read Cloud Drive when its
 * folder is readable, else pick the Cloud Drive folder). [tick] changes when a provider row below read something, so the card re-reads.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdentityCard(modifier: Modifier = Modifier, tick: Int = 0, onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    var own by remember { mutableIntStateOf(0) }
    var card by remember { mutableStateOf<ProfileIdentity.Card?>(null) }
    var readable by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf("") }
    LaunchedEffect(tick, own) {
        withContext(Dispatchers.IO) {
            card = runCatching { ProfileIdentity.load(ctx) }.getOrNull()
            readable = runCatching { VaultSource.picked(ctx, VaultSource.DRIVE_MOUNT)?.first?.reachable() == true }.getOrDefault(false)
        }
    }
    fun readDrive() {
        said = "reading Cloud Drive"
        scope.launch {
            val o = withContext(Dispatchers.IO) { runCatching { ConnectWays.fetchDrive(ctx, VaultSource.DRIVE_MOUNT) }.getOrElse { ConnectWays.Outcome(false, "✗ " + it.javaClass.simpleName) } }
            said = o.line.removePrefix("✓").removePrefix("✗").trim(); own++; onChanged()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { VaultSource.pickTree(ctx, uri, VaultSource.DRIVE_MOUNT); readDrive() }
    }
    val c = card
    KitCard(modifier.testTag("profile:identity")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                Text((c?.you?.takeIf { it.isNotBlank() } ?: "?").take(1).uppercase(), color = p.tileInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(c?.you?.takeIf { it.isNotBlank() } ?: "not identified", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("profile:identity:you"))
                Text(when { c == null -> "checking"; c.proved -> "● identified"; else -> "● nobody has proved who this phone belongs to" },
                    color = if (c?.proved == true) p.ok else p.warn, fontSize = 12.sp, modifier = Modifier.testTag("profile:identity:state"))
            }
        }
        if (c != null && c.proved) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                IdentityLine("Proved by", c.provedBy + (if (c.provedAt.isBlank()) "" else " · " + KitDates.relative(c.provedAt)), "profile:identity:proved-by")
                if (c.evidence.isNotBlank()) IdentityLine("Evidence", c.evidence, "profile:identity:evidence")
                if (c.name.isNotBlank()) IdentityLine("Name", c.name, "profile:identity:name")
            }
            Text("Also known as", color = p.textSecondary, fontSize = 12.sp)
            if (c.alsoKnownAs.isEmpty()) Text("no other identity proved on this phone yet", color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("profile:identity:aka-none"))
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("profile:identity:aka")) {
                c.alsoKnownAs.forEach { KitChip(it, null, tag = "profile:identity:aka:$it") }
            }
        } else if (c != null) {
            Text("No source has proved who you are. Pick the Cloud Drive folder that holds your repos (its owner and the credentials are read from it, no sign-in), or sign in with a provider below.",
                color = p.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("profile:identity:none"))
            KitActionBar(listOf(
                if (readable) KitAction("Read Cloud Drive", "profile:identity:fix") { readDrive() }
                else KitAction("Pick the Cloud Drive folder", "profile:identity:fix") { picker.launch(null) },
            ))
        }
        if (said.isNotBlank()) Text(said, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("profile:identity:said"))
    }
}

@Composable
private fun IdentityLine(k: String, v: String, tag: String) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().testTag(tag)) {
        Text(k, color = p.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(0.28f).padding(end = 10.dp))
        Text(v, color = p.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(0.72f))
    }
}
