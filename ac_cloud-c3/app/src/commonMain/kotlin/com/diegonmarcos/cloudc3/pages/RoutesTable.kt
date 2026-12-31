package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import androidx.compose.runtime.mutableStateMapOf
import com.diegonmarcos.cloudc3.pages.ProbeModel.Leg
import com.diegonmarcos.cloudc3.pages.ProbeModel.LegResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import com.diegonmarcos.cloudc3.pages.RoutesTableModel.Column as Col
import com.diegonmarcos.cloudc3.pages.ProbeModel.RowProbe
import com.diegonmarcos.cloudc3.cloud.C3Clock

/** #2358 where the Table's text leaves the app, and Back: the platform's (Android: clipboard, share sheet, document picker; the wasm page: the browser's). */
interface RoutesTableIo {
    fun copy(text: String, toast: String = "Copied")
    fun share(text: String, mime: String)
    fun saveCsv(name: String, csv: String)
    @Composable
    fun Back(onBack: () -> Unit)
}

/** Clipboard, share, CSV and Back of this target (Android: RoutesTableFragment.kt; the browser: src/wasmJsMain). */
@Composable
expect fun platformRoutesTableIo(): RoutesTableIo

/**
 * The Containers > Table page, the same on the phone and in the browser: the catalog (the API copy when it answers), overlaid with the deployed state,
 * narrowed to [project] (an id the declaration does not know is All) and to [only] (null = every row of the scope).
 */
@Composable
fun RoutesTablePage(
    project: String?, only: Set<String>?, fleet: FleetLive, stateStore: RoutesStateStore, prober: Prober?,
    onOpenUrl: (String) -> Unit, onContainer: (String) -> Unit, onMachines: () -> Unit,
) {
    // The SAME document the Topology page reads (ContainersSource); the API copy replaces the baked one when it answers.
    val version = ContainersSource.version
    // #1954 the deployed state (docker ps per VM, the old Stores Service and Declared pages) is read once per minute and shared with the Topology views
    val slice = remember { Declarations.fleet }
    val liveState = TopologyLiveState.shared
    LaunchedEffect(Unit) {
        ContainersSource.refresh(fleet)
        try { liveState.refresh(slice, fleet, { emptyList<TopologyModel.Run>() to null }) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { }
    }
    val live = liveState.live
    val initial = remember { stateStore.load() }
    RoutesTableScreen(
        typeOrder = Declarations.containerProjects.types,
        rows = remember(version, project, only, live) {
            val decl = Declarations.containerProjects
            val scope = project?.takeIf { decl.scopeKnown(it) }
            ContainersLive.overlay(
                ContainerProjects.rows(decl, ContainersSource.current(), scope),
                TopologyModel.Inputs(ContainersSource.current(), slice, TopologyModel.parseInfra(Declarations.infraSlice), live, Declarations.topology),
                // the undeclared containers belong to All and to the VM page of their host
                extras = { vm -> decl.scopeOf(scope).let { sc -> scope == null || (sc.project == null && sc.category == null && sc.vm.let { at -> at == null || at.removePrefix(decl.vm.prefix).let { it == decl.vm.all || it == vm } }) } },
            ).let { all -> only?.let { names -> all.filter { it.container in names } } ?: all }
        },
        initial = initial,
        onState = stateStore::save,
        prober = prober,
        store = RoutesProbeStore.shared,
        declarations = remember { Declarations.declarations },
        onOpenUrl = onOpenUrl,
        onOpen = { t ->
            when (t) {
                is RoutesTableModel.OpenTarget.Url -> onOpenUrl(t.url)
                is RoutesTableModel.OpenTarget.Container -> onContainer(t.name)
                // The VM's place is the Infra page VMs; C3 has no page per VM.
                is RoutesTableModel.OpenTarget.Vm -> onMachines()
                is RoutesTableModel.OpenTarget.Category -> Unit // handled inside the screen: it sets the category filter
            }
        },
    )
}


/** Where the chosen sort and filters live between launches. */
interface RoutesStateStore {
    fun load(): RoutesTableModel.State
    fun save(state: RoutesTableModel.State)
}

private val widths = mapOf(
    Col.STATUS to 56.dp,
    Col.PROJECT to 150.dp, Col.GROUP to 84.dp, Col.CATEGORY to 140.dp, Col.TYPE to 64.dp, Col.CONTAINER to 150.dp, Col.PUBLIC_URL to 250.dp, Col.AUTH_TYPE to 84.dp,
    Col.PRIVATE_URL to 190.dp, Col.VM_NAME to 100.dp, Col.VM_ADDR to 130.dp,
    Col.SERVICE to 120.dp, Col.ROLE to 100.dp, Col.COMPOSE to 150.dp, Col.TAG to 90.dp, Col.RUNNING_TAG to 100.dp, Col.LIVE to 230.dp, Col.DRIFT to 160.dp,
)
private val headers = mapOf(
    Col.STATUS to "Status",
    Col.PROJECT to "Project", Col.GROUP to "Cat1", Col.CATEGORY to "Cat2", Col.TYPE to "Type", Col.CONTAINER to "Container", Col.PUBLIC_URL to "Public URL", Col.AUTH_TYPE to "Auth Type",
    Col.PRIVATE_URL to "Private URL", Col.VM_NAME to "VM Name", Col.VM_ADDR to "VM IP:PORT",
    Col.SERVICE to "Service", Col.ROLE to "Role", Col.COMPOSE to "Compose project", Col.TAG to "Image tag", Col.RUNNING_TAG to "Running tag", Col.LIVE to "Live state", Col.DRIFT to "Drift",
)

/**
 * Containers > Table: one row per container with Category, Container, Public URL, Auth Type, Private URL, VM Name and
 * VM IP:PORT. A header tap sorts by that column (again to flip, with a triangle for the direction); Auth Type and VM
 * are multi-select chips; the count line says how many rows the filters leave. [initial] and [onState] carry the
 * sort and filters so the host can persist them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RoutesTableScreen(
    rows: List<RoutesTableModel.Row>,
    initial: RoutesTableModel.State = RoutesTableModel.State(),
    onState: (RoutesTableModel.State) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    onOpen: (RoutesTableModel.OpenTarget) -> Unit = {},
    /** Null = no probing (the lights stay grey). */
    prober: Prober? = null,
    store: RoutesProbeStore = remember { RoutesProbeStore() },
    /** data/declarations.json: container name -> declaration, for the More page. */
    declarations: JsonObject = JsonObject(emptyMap()),
    /** The Type labels in their declared order (data/container_projects.json::types), for the Type chips. */
    typeOrder: List<String> = emptyList(),
    /** The clipboard, the share sheet, the CSV file and Back: the platform's. */
    io: RoutesTableIo = platformRoutesTableIo(),
) {
    var state by remember { mutableStateOf(initial) }
    fun update(s: RoutesTableModel.State) { state = s; onState(s) }
    val lightOf: (RoutesTableModel.Row) -> ProbeModel.Light = { ProbeModel.light(it, store.results[it.key]) }
    val shown by remember(rows) { derivedStateOf { RoutesTableModel.view(rows, state, lightOf) } }
    val scroll = rememberScrollState()
    val c = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var sheetRow by remember { mutableStateOf<RoutesTableModel.Row?>(null) }
    var exportMenu by remember { mutableStateOf(false) }
    var detailRow by remember { mutableStateOf<RoutesTableModel.Row?>(null) }
    LaunchedEffect(rows, prober) { if (prober != null) store.run(rows, prober, force = false) }

    detailRow?.let { row ->
        io.Back { detailRow = null }
        DeclarationPage(row, declarations[row.container] as? JsonObject, onBack = { detailRow = null }, io = io)
        return
    }
    Column(Modifier.fillMaxSize().testTag(RoutesTags.SCREEN)) {
        // One vertical scroller: the filters, the sticky header and every row share the LazyColumn, so a short screen never starves the list.
        LazyColumn(Modifier.fillMaxSize().testTag(RoutesTags.LIST)) {
            item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                ChipRow("Status") {
                    ProbeModel.Light.entries.forEach { l ->
                        Chip(l.label, l.id in state.lights, RoutesTags.lightChip(l.id)) { update(RoutesTableModel.toggleLight(state, l.id)) }
                    }
                }
                ChipRow("Auth") {
                    RoutesTableModel.authOptions(rows).forEach { a ->
                        Chip(a.label, a.id in state.auth, RoutesTags.authChip(a.id)) { update(RoutesTableModel.toggleAuth(state, a.id)) }
                    }
                }
                ChipRow("VM") {
                    RoutesTableModel.vmOptions(rows).forEach { vm ->
                        Chip(vm, vm in state.vms, RoutesTags.vmChip(vm)) { update(RoutesTableModel.toggleVm(state, vm)) }
                    }
                }
                ChipRow("Project") {
                    RoutesTableModel.projectOptions(rows).forEach { pr ->
                        Chip(pr, pr in state.projects, RoutesTags.projectChip(pr)) { update(RoutesTableModel.toggleProject(state, pr)) }
                    }
                }
                ChipRow("Type") {
                    RoutesTableModel.typeOptions(rows, typeOrder).forEach { ty ->
                        Chip(ty, ty in state.types, RoutesTags.typeChip(ty)) { update(RoutesTableModel.toggleType(state, ty)) }
                    }
                }
                // #1954 the drift filter and the live summary exist once `docker ps` answered (the rows carry the live state)
                RoutesTableModel.driftOptions(rows).takeIf { it.isNotEmpty() }?.let { opts ->
                    ChipRow("Drift") {
                        opts.forEach { dr -> Chip(dr, dr in state.drifts, RoutesTags.driftChip(dr)) { update(RoutesTableModel.toggleDrift(state, dr)) } }
                    }
                    Text(ContainersLive.summary(rows), color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag(RoutesTags.LIVE_SUMMARY))
                }
                if (state.category.isNotEmpty()) ChipRow("Cat") {
                    Chip("${state.category}  \u00D7", true, RoutesTags.CATEGORY_CHIP) { update(state.copy(category = "")) }
                }
                SearchBox(state.query) { update(state.copy(query = it)) }
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        RoutesTableModel.countLine(shown.size, rows.size),
                        Modifier.weight(1f).testTag(RoutesTags.COUNT),
                        color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                    )
                    if (prober != null) Text(
                        if (store.running.value) "Checking\u2026" else "\u21BB Refresh",
                        Modifier.clickable(enabled = !store.running.value, role = Role.Button) {
                            scope.launch { store.run(rows, prober, force = true) }
                        }.padding(horizontal = 8.dp, vertical = 2.dp).testTag(RoutesTags.REFRESH),
                        color = c.primary, style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            }
            stickyHeader {
                Box(Modifier.fillMaxWidth().background(c.surfaceVariant)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Col.entries.forEach { col ->
                    val active = state.sort == col
                    val mark = if (!active) "" else if (state.ascending) " \u25B2" else " \u25BC"
                    Text(
                        headers.getValue(col) + mark,
                        Modifier.width(widths.getValue(col)).height(30.dp)
                            .clickable(role = Role.Button) { update(RoutesTableModel.toggleSort(state, col)) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag(RoutesTags.header(col))
                            .semantics { selected = active },
                        color = if (active) c.primary else c.onSurface,
                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text("More", Modifier.width(MORE_WIDTH + 28.dp).height(30.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                    color = c.onSurface, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
                Box(Modifier.align(Alignment.CenterEnd).background(c.surfaceVariant)) {
                    Text(
                        "\u22EE",
                        Modifier.clickable(role = Role.Button) { exportMenu = true }.padding(horizontal = 10.dp, vertical = 2.dp)
                            .testTag(RoutesTags.EXPORT).semantics { contentDescription = "Export table" },
                        color = c.primary, style = MaterialTheme.typography.titleMedium,
                    )
                    DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                        DropdownMenuItem(text = { Text("Copy table") }, modifier = Modifier.testTag(RoutesTags.EXPORT_COPY),
                            onClick = { exportMenu = false; io.copy(RoutesExport.tsv(RoutesExport.grid(shown, lightOf)), "Table copied") })
                        DropdownMenuItem(text = { Text("Export CSV\u2026") }, modifier = Modifier.testTag(RoutesTags.EXPORT_CSV),
                            onClick = { exportMenu = false; io.saveCsv("containers.csv", RoutesExport.csv(RoutesExport.grid(shown, lightOf))) })
                        DropdownMenuItem(text = { Text("Export Markdown") }, modifier = Modifier.testTag(RoutesTags.EXPORT_MD),
                            onClick = { exportMenu = false; io.share(RoutesExport.markdown(RoutesExport.grid(shown, lightOf)), "text/markdown") })
                    }
                }
                }
            }
            itemsIndexed(shown, key = { i, r -> "$i/${r.container}/${r.publicUrl}/${r.privateUrl}" }) { index, r ->
                Row(Modifier.fillMaxWidth().horizontalScroll(scroll).border(BorderStroke(0.5.dp, c.outline.copy(alpha = 0.25f))),
                    verticalAlignment = Alignment.CenterVertically) {
                    Col.entries.forEach { col ->
                        if (col == Col.STATUS) {
                            val light = lightOf(r)
                            Box(
                                Modifier.width(widths.getValue(col)).height(30.dp)
                                    .clickable(role = Role.Button) { sheetRow = r }
                                    .testTag(RoutesTags.light(index))
                                    .semantics { contentDescription = "Status ${light.id}" },
                                contentAlignment = Alignment.Center,
                            ) { Box(Modifier.size(14.dp).clip(CircleShape).background(lightColor(light))) }
                            return@forEach
                        }
                        val text = r.text(col)
                        val open = col == Col.PUBLIC_URL && text.isNotBlank()
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            Text(
                                text,
                                Modifier.width(widths.getValue(col)).padding(horizontal = 8.dp, vertical = 5.dp)
                                    .combinedClickable(
                                        role = Role.Button,
                                        onClick = { if (open) onOpenUrl("https://$text") },
                                        onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                                    )
                                    .testTag(RoutesTags.cell(col)),
                                color = if (open) c.primary else c.onSurface,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val target = RoutesTableModel.openTarget(col, text)
                            fun doOpen() {
                                if (target is RoutesTableModel.OpenTarget.Category) update(state.copy(category = target.name))
                                else if (target != null) onOpen(target)
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Copy") }, enabled = text.isNotBlank(),
                                    modifier = Modifier.testTag(RoutesTags.MENU_COPY),
                                    onClick = { menu = false; io.copy(text) })
                                DropdownMenuItem(text = { Text("Open") }, enabled = target != null,
                                    modifier = Modifier.testTag(RoutesTags.MENU_OPEN),
                                    onClick = { menu = false; doOpen() })
                                DropdownMenuItem(text = { Text("Copy & Open") }, enabled = target != null && text.isNotBlank(),
                                    modifier = Modifier.testTag(RoutesTags.MENU_COPY_OPEN),
                                    onClick = { menu = false; io.copy(text); doOpen() })
                            }
                        }
                    }
                    Text("More", Modifier.width(MORE_WIDTH).clickable(role = Role.Button) { detailRow = r }
                        .padding(horizontal = 8.dp, vertical = 5.dp).testTag(RoutesTags.more(index)),
                        color = c.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
    sheetRow?.let { r ->
        LightSheet(r, store.results[r.key], lightOf(r), canRetest = prober != null,
            onRetest = { if (prober != null) scope.launch { store.retest(r, prober) } },
            onDismiss = { sheetRow = null })
    }
}

private val MORE_WIDTH = 72.dp

@Composable
private fun lightColor(l: ProbeModel.Light): Color = when (l) {
    ProbeModel.Light.GREEN -> Color(0xFF2E9E5B)
    ProbeModel.Light.YELLOW -> Color(0xFFE0A800)
    ProbeModel.Light.RED -> Color(0xFFD64545)
    ProbeModel.Light.GREY -> MaterialTheme.colorScheme.outline
}


/** The breakdown under a row's light: each leg's DNS result, HTTP status, latency, error and checked-at time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LightSheet(
    row: RoutesTableModel.Row, probe: ProbeModel.RowProbe?, light: ProbeModel.Light,
    canRetest: Boolean, onRetest: () -> Unit, onDismiss: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag(RoutesTags.SHEET)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).clip(CircleShape).background(lightColor(light)))
                Text("  ${row.container} \u00B7 ${light.label}", style = MaterialTheme.typography.titleMedium, color = c.onSurface)
            }
            Text(ProbeModel.summary(light, probe), Modifier.padding(top = 2.dp, bottom = 8.dp), color = c.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            val legs = ProbeModel.legsOf(row)
            if (legs.isEmpty()) Text("No endpoint to check.", color = c.onSurface, style = MaterialTheme.typography.bodyMedium)
            legs.forEach { (leg, target) ->
                val r = probe?.legs?.get(leg)
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(RoutesTags.leg(leg.id)).semantics(mergeDescendants = true) {}) {
                    Text("${leg.label}: ${r?.status?.name ?: "NOT CHECKED"}", fontWeight = FontWeight.SemiBold,
                        color = c.onSurface, style = MaterialTheme.typography.bodyMedium)
                    Text(target, color = c.primary, style = MaterialTheme.typography.bodySmall)
                    if (r != null) {
                        Text("DNS: ${r.dns.ifBlank { "n/a (address literal)" }}", color = c.onSurface, style = MaterialTheme.typography.bodySmall)
                        Text("HTTP: ${r.http?.toString() ?: "no reply"}   Latency: ${r.latencyMs?.let { "$it ms" } ?: "n/a"}",
                            color = c.onSurface, style = MaterialTheme.typography.bodySmall)
                        if (r.error.isNotBlank()) Text("Error: ${r.error}", color = c.onSurface, style = MaterialTheme.typography.bodySmall)
                        Text("Checked: ${C3Clock.hms(r.checkedAt)} (${r.source})", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (probe?.containerDown == true) Text("Fleet API: container not running", color = c.error, style = MaterialTheme.typography.bodySmall)
            Text("Re-test", Modifier.padding(vertical = 10.dp).clickable(enabled = canRetest, role = Role.Button) { onRetest() }
                .testTag(RoutesTags.RETEST), color = if (canRetest) c.primary else c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The More page: the container's whole declaration in readable sections, a raw-JSON toggle and copy. */
@Composable
fun DeclarationPage(row: RoutesTableModel.Row, decl: JsonObject?, onBack: () -> Unit, io: RoutesTableIo = platformRoutesTableIo()) {
    val c = MaterialTheme.colorScheme
    var raw by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(c.surface).testTag(RoutesTags.DECL_PAGE)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2190", Modifier.clickable(role = Role.Button) { onBack() }.padding(horizontal = 10.dp, vertical = 6.dp).testTag(RoutesTags.DECL_BACK),
                color = c.primary, style = MaterialTheme.typography.titleLarge)
            Text(row.container, Modifier.weight(1f), color = c.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (raw) "Readable" else "Raw JSON", Modifier.clickable(role = Role.Button) { raw = !raw }.padding(8.dp).testTag(RoutesTags.DECL_RAW),
                color = c.primary, style = MaterialTheme.typography.labelLarge)
            if (decl != null) Text("Copy", Modifier.clickable(role = Role.Button) { io.copy(DeclarationModel.raw(decl)) }.padding(8.dp)
                .testTag(RoutesTags.DECL_COPY), color = c.primary, style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            // #1148 every metadata field of the declared container (group, category, image, host ... ), from the same document as the table.
            if (row.meta.isNotEmpty()) {
                Text("Metadata", Modifier.padding(top = 4.dp, bottom = 4.dp).testTag(RoutesTags.DECL_META), color = c.primary,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                row.meta.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("routes_meta_$k")) {
                        Text(k, Modifier.width(120.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text(v.ifBlank { "-" }, Modifier.weight(1f), color = c.onSurface, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            when {
                decl == null -> Text("No declaration is carried for ${row.container}.", color = c.onSurface, style = MaterialTheme.typography.bodyMedium)
                raw -> Text(DeclarationModel.raw(decl), Modifier.testTag("routes_decl_rawtext"), color = c.onSurface,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                else -> DeclarationModel.sections(decl).forEach { sec ->
                    Text(sec.title, Modifier.padding(top = 12.dp, bottom = 4.dp), color = c.primary, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    sec.lines.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(k, Modifier.width(120.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Text(v, Modifier.weight(1f), color = c.onSurface, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBox(query: String, onQuery: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(query) }
    val latest by rememberUpdatedState(onQuery)
    LaunchedEffect(text) {
        if (text != query) { delay(SEARCH_DEBOUNCE_MS); latest(text) }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(8.dp))
            .border(BorderStroke(1.dp, c.outline.copy(alpha = 0.4f)), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text("Search all columns", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            BasicTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth().testTag(RoutesTags.SEARCH),
            )
        }
        if (text.isNotEmpty()) {
            Text(
                "\u00D7",
                Modifier.clickable(role = Role.Button) { text = ""; latest("") }.padding(horizontal = 8.dp)
                    .testTag(RoutesTags.SEARCH_CLEAR).semantics { contentDescription = "Clear search" },
                color = c.onSurface, style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

private const val SEARCH_DEBOUNCE_MS = 200L

/** Probes one endpoint and, optionally, asks the fleet API which containers it sees down. */
interface Prober {
    suspend fun probe(leg: Leg, target: String): LegResult

    /** Names of declared containers the FLEET API (c3-infra-api) reports not running; null = it could not say. */
    suspend fun containersDown(): Set<String>?
}

/**
 * The probe results the Table shows: observable state, a timestamped cache, bounded parallelism. One instance is
 * kept for the process so leaving the page and coming back shows the last results instead of starting grey.
 */
class RoutesProbeStore {
    val results = mutableStateMapOf<String, RowProbe>()
    val running = mutableStateOf(false)
    val lastRunAt = mutableStateOf(0L)

    /**
     * Probe every leg of [rows] with at most [parallelism] requests in flight. A leg whose cached result is fresher
     * than [ProbeModel.DEFAULT_TTL_MS] is kept unless [force]. The fleet API's down list is asked once per run and
     * turns those rows RED; the whole run is then judged for off-mesh ([ProbeModel.applyMeshVerdict]).
     */
    suspend fun run(rows: List<RoutesTableModel.Row>, prober: Prober, force: Boolean, parallelism: Int = 8, now: () -> Long = C3Clock::nowMs) {
        if (running.value) return
        running.value = true
        try {
            coroutineScope {
                val down = async { prober.containersDown() }
                val gate = Semaphore(parallelism)
                val jobs = rows.flatMap { row ->
                    ProbeModel.legsOf(row).map { (leg, target) ->
                        async {
                            val cached = results[row.key]?.legs?.get(leg)
                            if (!force && cached != null && ProbeModel.isFresh(cached, now()) && cached.target == target) return@async
                            val r = gate.withPermit { prober.probe(leg, target) }
                            val old = results[row.key] ?: RowProbe()
                            results[row.key] = old.copy(legs = old.legs + (leg to r))
                        }
                    }
                }
                jobs.awaitAll()
                val downSet = down.await()
                if (downSet != null) rows.forEach { r ->
                    val old = results[r.key] ?: RowProbe()
                    results[r.key] = old.copy(containerDown = r.container in downSet)
                }
                val judged = ProbeModel.applyMeshVerdict(results.toMap())
                judged.forEach { (k, v) -> if (results[k] != v) results[k] = v }
                lastRunAt.value = now()
            }
        } finally {
            running.value = false
        }
    }

    /** Re-test one row (the sheet's button): its legs only, fresh. */
    suspend fun retest(row: RoutesTableModel.Row, prober: Prober, now: () -> Long = C3Clock::nowMs) {
        val fresh = ProbeModel.legsOf(row).map { (leg, target) -> leg to prober.probe(leg, target) }.toMap()
        val old = results[row.key] ?: RowProbe()
        results[row.key] = old.copy(legs = old.legs + fresh)
        lastRunAt.value = now()
    }

    companion object {
        /** The process-wide cache. */
        val shared = RoutesProbeStore()
    }
}
