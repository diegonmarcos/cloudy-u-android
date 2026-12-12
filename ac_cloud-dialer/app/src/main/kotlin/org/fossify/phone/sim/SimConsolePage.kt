package org.fossify.phone.sim

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.superapp.bottomnav.PageTabsView
import com.diegonmarcos.superapp.perms.PermsPages
import com.diegonmarcos.superapp.perms.rememberRawPermAsk
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.phone.helpers.rememberFleetDataset
import org.fossify.phone.nav.DialerNav

/** #2102 the SIMs page: a top-nav strip (All, then one page per SIM), a permission card, and the section cards of each SIM. */
object SimConsolePage {
    const val TAG_PERMS = "dialer_sim_perms"
    const val TAG_GRANT = "dialer_sim_grant_perms"
    const val TAG_REQUEST_GRANT = "dialer_sim_request_grant"
    const val TAG_APP_SETTINGS = "dialer_sim_app_settings"
    const val TAG_TABS = "dialer_sim_tabs"
    const val ALL_LABEL = "All"
    /** libs:perms catalogue ids the live SIM data needs. */
    val GRANT_IDS: Array<String> = arrayOf("phone_state", "phone_numbers", "fine_location", "coarse_location")
    const val PLATFORM_LIMIT = "Android has no API for a third-party app to read a SIM's PIN or PUK, and the EID needs carrier privileges. " +
        "These values are typed here and kept in the Cloud Account vault under the sim.secrets grant; nothing is read from the SIM."
}

@Composable
internal fun rememberSimLive(subId: Int?): Pair<SimLive?, SimPerms> {
    val ctx = LocalContext.current
    val reader = remember { SimLiveReader(ctx) }
    var perms by remember { mutableStateOf(reader.perms()) }
    var live by remember(subId) { mutableStateOf<SimLive?>(null) }
    var tick by remember(subId) { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { val p = reader.perms(); if (p != perms) perms = p; delay(2000) } }
    DisposableEffect(subId, perms) {
        val stop: () -> Unit = if (subId != null) reader.listen(subId) { tick++ } else ({})
        onDispose { stop() }
    }
    LaunchedEffect(subId) { while (true) { delay(10_000); tick++ } }
    LaunchedEffect(subId, perms, tick) {
        if (subId != null) { delay(150); live = withContext(Dispatchers.IO) { reader.snapshot(subId) } }
    }
    return live to perms
}

/** The permission card: each row shows the real state; a missing one asks right here (system dialog), and Perms opens the row on Dialer's own Configs > Perms page. */
@Composable
private fun PermissionCard(perms: SimPerms, c: ThemeColors) {
    val ctx = LocalContext.current
    val ask = rememberRawPermAsk { }
    fun page(vararg ids: String) { org.fossify.phone.configs.DialerPermsLink.open(ctx, ids.toList()) }
    ConsoleCard("Permissions", c, Modifier.testTag(SimConsolePage.TAG_PERMS), subtitle = "What the live SIM data is read with") {
        ConsoleRow("Phone state", if (perms.phoneState) "Granted" else "Missing: SIM list, operator, RAT, signal, data state", c, onClick = { page("phone_state") })
        ConsoleRow("Phone numbers", if (perms.phoneNumbers) "Granted" else "Missing: the line number of each SIM", c, onClick = { page("phone_numbers") })
        ConsoleRow("Location (fine)", if (perms.location) "Granted" else "Missing: Android hides cell info (band, channel, PCI, cell id, timing advance) without it", c, onClick = { page("fine_location") })
        ActionRow {
            if (!perms.all) {
                KitStoreQuick("Grant permissions", KitStoreRow.BLUE_FILL, Modifier.testTag(SimConsolePage.TAG_GRANT), onClick = {
                    val missing = listOfNotNull(
                        android.Manifest.permission.READ_PHONE_STATE.takeIf { !perms.phoneState }, android.Manifest.permission.READ_PHONE_NUMBERS.takeIf { !perms.phoneNumbers },
                        android.Manifest.permission.ACCESS_FINE_LOCATION.takeIf { !perms.location }, android.Manifest.permission.ACCESS_COARSE_LOCATION.takeIf { !perms.location },
                    ).toTypedArray()
                    ask(missing)
                })
                KitStoreQuick("Open app settings", KitStoreRow.RULE, Modifier.testTag(SimConsolePage.TAG_APP_SETTINGS), onClick = { PermsPages.openAppInfo(ctx, ctx.packageName) })
            }
            KitStoreQuick("Perms page", KitStoreRow.RULE, onClick = { page(*SimConsolePage.GRANT_IDS, SimGrant.ROW_ID) })
        }
    }
}

/** The top-nav strip: libs:bottomnav's PageTabsView with the declared All page and one generated page per SIM. */
@Composable
private fun SimTabStrip(cards: List<SimCard>, selectedKey: String?, c: ThemeColors) {
    val decl = DialerNav.decl.section(DialerNav.SIMS)?.pages?.firstOrNull()
    val allId = decl?.id ?: DialerNav.SIMS
    val pages = remember(cards, allId) { SimTabs.pages(allId, SimConsolePage.ALL_LABEL, cards) }
    val selected = selectedKey?.let { SimTabs.PAGE_PREFIX + it } ?: allId
    AndroidView(
        factory = { ctx ->
            PageTabsView(ctx).apply {
                underTopChrome = false
                onSelect = { p -> SimsNavState.selected = SimTabs.keyOf(p.id) }
                onReselect = {}
            }
        },
        update = { v ->
            // the strip's surface comes from build.json (ui.sections[sims].background) through NavDecl.stripSurface
            v.surface = DialerNav.decl.stripSurface(DialerNav.SIMS, c.dark)
            v.pages = pages
            v.selectedId = selected
        },
        modifier = Modifier.fillMaxWidth().testTag(SimConsolePage.TAG_TABS),
    )
}

@Composable
internal fun SimsConsole(data: List<SimUsageBlock>, store: SimManualStore?, schema: SimSchema?, c: ThemeColors) {
    val sel = SimsNavState.selected
    val block = data.firstOrNull { SimFields.key(it.card) == sel }
    val (_, perms) = rememberSimLive(null)
    Column(Modifier.fillMaxSize().testTag(SimPages.TAG_SIMS)) {
        SimTabStrip(data.map { it.card }, block?.let { SimFields.key(it.card) }, c)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height(4.dp))
            PermissionCard(perms, c)
            if (data.isEmpty()) KitStoreCaption("No SIM detected", color = c.inkDim)
            if (block != null) {
                SimCardColumn(block, store, schema, c, Modifier.fillMaxWidth().testTag(SimSubPages.TAG_DETAIL))
            } else if (data.isNotEmpty()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val w: Dp = if (maxWidth >= 700.dp) (maxWidth - 12.dp * (data.size - 1)) / data.size else 340.dp
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                        data.forEach { b -> SimCardColumn(b, store, schema, c, Modifier.width(w).testTag(SimSubPages.TAG_LIST_ROW + SimFields.key(b.card))) }
                    }
                }
            }
            Spacer(Modifier.height(96.dp))
        }
    }
}

/** One SIM or eSIM profile as a column of section cards; used by its own page and, side by side, by All. */
@Composable
internal fun SimCardColumn(b: SimUsageBlock, store: SimManualStore?, schema: SimSchema?, c: ThemeColors, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val askNumber = rememberRawPermAsk { }
    val card = b.card
    val key = SimFields.key(card)
    var manual by remember(key) { mutableStateOf(b.manual) }
    var editing by remember(key) { mutableStateOf<String?>(null) }
    var revealed by remember(key) { mutableStateOf(setOf<String>()) }
    var secrets by remember(key) { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var note by remember(key) { mutableStateOf("") }
    LaunchedEffect(key, store) {
        secrets = withContext(Dispatchers.IO) { schema?.secretIds.orEmpty().associateWith { store?.secret(key, it) } }
    }
    val (live, perms) = rememberSimLive(card.subscriptionId.takeIf { card.active })
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConsoleCard(SimFields.title(card).ifBlank { "SIM" }, c, subtitle = listOfNotNull(card.carrier, card.iccid?.takeLast(4)?.let { "…$it" }).joinToString(" · ")) {
            ChipRow(SimConsole.chips(card, live))
            if (card.active) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                SignalBar(live?.level ?: card.signalLevel, live?.dbm, c)
                KitStoreCaption(listOfNotNull(SimLiveRows.ok(live?.dbm)?.let { "$it dBm" }, live?.rat).joinToString(" · ").ifEmpty { "signal n/a" }, color = c.onIsland)
            }
        }
        SimConsole.sections(schema, card.active).forEach { sec ->
            when (sec.kind) {
                SimConsole.QR -> SimQrCard(card, manual, c, onNumber = { n ->
                    if (store?.save(key, "number", n) == true) manual = SimManual(manual.values + ("number" to n)) else note = "Not saved: no sim-fields declaration yet"
                }, onAllow = if (perms.phoneNumbers) null else ({ askNumber(SimQrSpec.NUMBER_PERMS) }))
                SimConsole.DETECTED -> {
                    val shown = SimFields.detected(card, manual)
                    val copyable = SimFields.detected(card, manual, reveal = true)
                    ConsoleCard(sec.title, c) {
                        shown.forEachIndexed { i, r ->
                            ConsoleRow(r.label, r.value, c, Modifier.testTag(SimSubPages.TAG_FIELD + "detected:" + r.label), onCopy = { copyToClipboard(ctx, r.label, copyable[i].value, false) })
                        }
                    }
                }
                SimConsole.RADIO -> ConsoleCard(sec.title, c, subtitle = "Live: updates as the modem reports") {
                    if (live == null) KitStoreCaption("Reading…", color = c.onIsland)
                    else SimLiveRows.radio(live, perms).forEach { r -> if (r.heading) ConsoleHeading(r.label, c) else ConsoleRow(r.label, r.value, c, onCopy = { copyToClipboard(ctx, r.label, r.value, false) }) }
                }
                SimConsole.DATA -> ConsoleCard(sec.title, c, subtitle = "Interface, addresses and link estimates of the mobile data network") {
                    if (live == null) KitStoreCaption("Reading…", color = c.onIsland)
                    else SimLiveRows.data(live, perms).forEach { r -> ConsoleRow(r.label, r.value, c, onCopy = { copyToClipboard(ctx, r.label, r.value, false) }) }
                }
                SimConsole.USAGE -> UsageCard(b, c)
                else -> if (schema != null && store != null) ConsoleCard(sec.title, c, subtitle = sec.subtitle) {
                    val hasSecret = sec.fieldIds.any { it in schema.secretIds }
                    if (hasSecret) KitStoreCaption(SimConsolePage.PLATFORM_LIMIT, color = c.onIsland.copy(alpha = 0.7f))
                    sec.fieldIds.mapNotNull { id -> schema.fields.firstOrNull { it.id == id } }.forEach { f ->
                        val secret = f.secret
                        val stored: String? = if (secret) secrets[f.id] else manual[f.id]
                        val value = when {
                            secret && stored == null -> schema.vault.unavailable
                            stored.isNullOrEmpty() -> "-"
                            secret && f.id !in revealed -> SimMask.secret(stored)
                            else -> stored.orEmpty()
                        }
                        if (editing == f.id) {
                            SimEditor(f, stored.orEmpty(), c, onCancel = { editing = null }, onSave = { v ->
                                editing = null
                                if (store.save(key, f.id, v)) {
                                    if (secret) secrets = secrets + (f.id to v) else manual = SimManual(manual.values + (f.id to v))
                                } else note = "Not saved: " + schema.vault.unavailable
                            })
                        } else {
                            ConsoleRow(f.label, value, c, Modifier.testTag(SimSubPages.TAG_FIELD + f.id),
                                onClick = if (secret) ({ revealed = if (f.id in revealed) revealed - f.id else revealed + f.id }) else ({ editing = f.id }),
                                onCopy = { if (!stored.isNullOrEmpty()) copyToClipboard(ctx, f.label, stored, secret) },
                                trailing = { if (secret && stored != null) KitStoreQuick("Edit", KitStoreRow.BLUE_FILL, onClick = { editing = f.id }) })
                            if (secret && !stored.isNullOrEmpty()) ActionRow {
                                KitStoreQuick(if (f.id in revealed) "Hide" else "Reveal", KitStoreRow.RULE, onClick = { revealed = if (f.id in revealed) revealed - f.id else revealed + f.id })
                                KitStoreQuick("Copy", KitStoreRow.RULE, onClick = { copyToClipboard(ctx, f.label, stored, true) })
                            }
                        }
                    }
                    if (hasSecret && sec.fieldIds.any { f -> secrets.containsKey(f) && secrets[f] == null && f in schema.secretIds }) ActionRow {
                        KitStoreQuick("Request ${schema.vault.grant} grant", KitStoreRow.AMBER_FILL, Modifier.testTag(SimConsolePage.TAG_REQUEST_GRANT), onClick = {
                            // #2102 asked from Dialer itself: Cloud Account answers in the background, nothing of it opens; the Perms row shows the state
                            scope.launch { val held = withContext(Dispatchers.IO) { SimGrant.request(ctx) }
                                if (held == null) Toast.makeText(ctx, "Cloud Account did not answer", Toast.LENGTH_SHORT).show()
                                else { secrets = withContext(Dispatchers.IO) { schema.secretIds.associateWith { store.secret(key, it) } } } }
                        })
                        KitStoreQuick("Perms row", KitStoreRow.RULE, onClick = { org.fossify.phone.configs.DialerPermsLink.open(ctx, listOf(SimGrant.ROW_ID)) })
                    }
                }
            }
        }
        if (note.isNotEmpty()) KitStoreCaption(note, color = KitStoreRow.BAD)
    }
}
