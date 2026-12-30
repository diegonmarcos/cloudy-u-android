package com.diegonmarcos.cloudc3.cloud
/* #2358 the sheet and its declared Infos tab are shared by the APK and the web; the Actions tab is [platformContainerActions]. */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The Actions tab of this target's container sheet. */
@Composable
expect fun platformContainerActions(
    name: String, vm: String, service: String,
    pub: Services.PublicService?, priv: Services.PrivateService?, openUrl: String,
    onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
)

/**
 * What a container icon opens on the C3 page.
 *
 * Every tile on that dashboard IS a docker/podman container, and tapping one
 * used to do exactly one thing — open its URL in the browser. That threw away
 * everything the estate already declares about the box and left no way to act
 * on it from the phone at all.
 *
 * The sheet has two tabs, each split the same way:
 *
 *   Infos    | Container: where it runs, how it is addressed
 *            | App:       what it serves and who may reach it
 *   Actions  | Container: start · stop · restart · update · logs
 *            | App:       open · copy · service start · service stop
 *
 * THE SPLIT IS NOT COSMETIC. c3-infra-api addresses a container and its
 * service through different routes (/containers/{name} vs /services/{service}),
 * because restarting the box and restarting what runs inside it are different
 * operations with different blast radius. The UI shows them apart for the same
 * reason.
 *
 * Everything under Infos is DECLARATIVE — read from the same
 * data/services_{public,private}.json the dashboard itself is built from, so
 * the sheet cannot disagree with the tile that opened it, and it renders
 * instantly with no network call. Only Actions talk to the network.
 */
object ContainerSheet {

    /** The container a sheet is open on. A host keeps one of these in state and clears it on dismiss. */
    data class Target(val containerName: String, val label: String, val openUrl: String)

    /** [onDismiss] lets the Home down list re-measure once the sheet closes, so a box an
     *  action brought back leaves the list on the reading that proved it, not on a guess.
     *  [onOpenUrl] is the host's browser seam, the one every service row uses. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Sheet(target: Target, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
        val p = LocalKitPalette.current
        val containerName = target.containerName
        val pub = remember(containerName) { Services.publicServices().firstOrNull { it.name == containerName } }
        val priv = remember(containerName) { Services.privateServices().firstOrNull { it.name == containerName } }

        // vm and service are what every ops route is keyed by; without a vm
        // there is nothing to POST to and the Actions tab says so rather than
        // offering buttons that would 404.
        val vm = pub?.vm ?: priv?.vm ?: ""
        val service = pub?.service ?: priv?.service ?: containerName

        var tab by remember { mutableStateOf("infos") }
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = p.surface,
            contentColor = p.textPrimary,
        ) {
            Header(target.label, containerName, vm)
            // #868 the sheet's two tabs are libs:bottomnav's pill strip, not a TabLayout. A sheet has
            // no toolbar above it, so the strip adds no status-bar inset of its own.
            NavBarTopSecondRow(
                pages = listOf(NavPage("infos", "Infos", "info"), NavPage("actions", "Actions", "bolt")),
                selectedId = tab,
                onSelect = { page -> tab = page.id },
                underTopChrome = false,
            )
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (tab == "infos") Infos(containerName, vm, service, pub, priv)
                else platformContainerActions(containerName, vm, service, pub, priv, target.openUrl, onOpenUrl, onDismiss)
            }
        }
    }

    // ── Infos ────────────────────────────────────────────────────────────

    @Composable
    private fun Infos(
        name: String, vm: String, service: String,
        pub: Services.PublicService?, priv: Services.PrivateService?,
    ) {
        val p = LocalKitPalette.current
        Block("Container") {
            Kv("Name", name)
            Kv("VM", vm.ifBlank { "—" })
            Kv("Private DNS", (pub?.privateDns ?: priv?.privateDns).orEmpty().ifBlank { "—" })
            Kv("Protocol", priv?.protocol.orEmpty().ifBlank { "—" })
            Kv("Category", (pub?.category ?: priv?.category).orEmpty().ifBlank { "—" })
            priv?.dbEngine?.takeIf { it.isNotBlank() && it != "null" }?.let { Kv("DB engine", it) }
        }
        Block("App") {
            Kv("Service", service)
            Kv("Public URL", pub?.publicUrl.orEmpty().ifBlank { "not published" })
            Kv("Auth", pub?.auth.orEmpty().ifBlank { if (pub == null) "private (mesh only)" else "—" })
            Kv("Exposure", if (pub != null) "public via Caddy" else "private — reachable over WireGuard only")
        }

        // App-specific configuration. The generic fields above describe the box;
        // these describe the JOB — Caddy's routes, WireGuard's mesh, Authelia's
        // guard list. Long lists are expected here (41 public routes), so each
        // block is its own card and the pane scrolls.
        val extras = ContainerConfigs.forContainer(name)
        for (b in extras) {
            Block(b.title) {
                if (b.subtitle.isNotBlank()) Text(b.subtitle, color = p.textSecondary, fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 2.dp))
                for ((k, v) in b.rows) Kv(k, v)
            }
        }

        Note(
            "Declared, not probed. Every value above comes from data/services_public.json, " +
                "data/services_private.json and data/mesh.json — the same files the dashboard tile " +
                "was built from, so this sheet cannot disagree with the icon that opened it, and it " +
                "still reads correctly with the mesh down." +
                if (extras.isEmpty()) "\n\nNo app-specific config block is written for this " +
                    "container yet; ContainerConfigs is where one goes." else "",
        )
    }

    // ── small composables ────────────────────────────────────────────────

    @Composable
    private fun Header(label: String, name: String, vm: String) {
        val p = LocalKitPalette.current
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 4.dp, end = 18.dp, bottom = 8.dp)) {
            Text(label, color = p.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(if (vm.isBlank()) name else "$name · $vm", color = p.textSecondary, fontSize = 12.sp)
        }
    }

    @Composable
    internal fun Block(title: String, content: @Composable ColumnScope.() -> Unit) {
        val p = LocalKitPalette.current
        val shape = RoundedCornerShape(14.dp)
        Column(
            Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, end = 14.dp)
                .background(p.surfaceSelected, shape).border(1.dp, p.hairline, shape)
                .padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 12.dp),
        ) {
            Text(title, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp))
            content()
        }
    }

    @Composable
    internal fun Kv(k: String, v: String) {
        val p = LocalKitPalette.current
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(k, color = p.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            SelectionContainer(Modifier.weight(1.4f)) {
                Text(v, color = p.textPrimary, fontSize = 13.sp, textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }

    @Composable
    internal fun ActionRow(label: String, detail: String, onTap: () -> Unit) {
        val p = LocalKitPalette.current
        Row(
            Modifier.fillMaxWidth().testTag("c3:sheet:action:$label").clickable { onTap() }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(label, color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(detail, color = p.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.weight(1.2f))
        }
    }

    @Composable
    internal fun Note(text: String) {
        val p = LocalKitPalette.current
        Text(text, color = p.textSecondary, fontSize = 12.sp, lineHeight = 16.sp,
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, top = 12.dp, end = 18.dp, bottom = 16.dp))
    }
}
