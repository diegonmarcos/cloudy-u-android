package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.QrCode
import com.diegonmarcos.superapp.vcard.VCardView
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.ids
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.health.WebHealth
import com.diegonmarcos.cloudme.money.WebMoney
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The web host's file picker and download. Android draws its pages with its own Activity launchers, so it has none. */
internal class WebFiles(val pick: (onText: (String?) -> Unit) -> Unit, val save: (name: String, text: String) -> Unit)

internal expect val webFiles: WebFiles?

/** #2529 a Scroll page over libs:wallet, which only the web source set names here; the phone's root never asks (SectionScreen hosts WalletAndroidEnv). */
@Composable
internal expect fun WebWalletScroll(platform: AppPlatform, page: String)

/** The browser draws [matrix] with its quiet zone and downloads it as [name]; answers the line to show. Android saves through MediaStore instead. */
/** The browser tells [FleetClock] its zone; on the phone MainActivity does. */
internal expect fun installLocalZone()

internal expect fun webSavePng(matrix: Array<BooleanArray>, name: String): String?

/** The kit's palette over the app's colours, as MainActivity gives it on the phone. */
private val mePalette = KitPalette(
    surface = MeColors.surface, surfaceSelected = MeColors.surfaceHigh, textPrimary = MeColors.text, textSecondary = MeColors.textDim,
    accent = MeColors.primary, hairline = MeColors.outline, tileInk = MeColors.onPrimary,
)

/**
 * #2354 the root the web page draws, from the same declaration the APK packs: the computed build.json::ui.sections (sections.json), its
 * two rows per group and container strips, and each page's content file (ui/<section>/<page>.json, the APK's asset, served beside the app).
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val scheme = darkColorScheme(
        primary = MeColors.primary, onPrimary = MeColors.onPrimary, background = MeColors.bg, surface = MeColors.surface,
        onSurface = MeColors.text, onSurfaceVariant = MeColors.textDim, surfaceVariant = MeColors.surfaceHigh, outline = MeColors.outline,
    )
    remember { installLocalZone() }
    val nav = remember { NavDecl.parse(platform.docs.require("sections.json"), platform.docs.require("bottom_nav.json")) }
    val home = remember {
        nav.sections.firstOrNull { it.path(start).isNotEmpty() } ?: nav.section(start) ?: nav.default()!!
    }
    var sectionId by remember { mutableStateOf(home.id) }
    var pageId by remember { mutableStateOf(start) }
    var fullTree by remember { mutableStateOf(false) }
    val repoGroup = remember { repoTree(platform)?.group.orEmpty() }
    val section = nav.section(sectionId) ?: home
    val page = section.page(pageId)?.leaf() ?: NavPage(section.id, section.label, section.icon)
    val chain = section.path(page.id)
    val open: (String) -> Unit = { target ->
        // the phone's target grammar: page:<section>/<page>, extapp:<app>, or an https address
        if (target.startsWith("extapp:")) platform.actions.openFleetApp(target.removePrefix("extapp:").substringBefore('/'))
        else if (target.startsWith("page:")) {
            val parts = target.removePrefix("page:").split('/')
            nav.section(parts[0])?.let { sectionId = it.id; pageId = parts.getOrNull(1) }
        } else if (target.startsWith("https://")) platform.actions.openUrl(target)
    }
    val select: (NavPage) -> Unit = { tab ->
        if (tab.action.isNotBlank()) open(tab.action) else { pageId = tab.leaf().id }
    }
    CompositionLocalProvider(LocalAppPlatform provides platform, LocalMeTarget provides open) {
        MaterialTheme(colorScheme = scheme) {
            CloudKitTheme(mePalette) {
            Column(Modifier.fillMaxSize().background(MeColors.bg)) {
                NavBarTopSecondRow(
                    nav.sections.map { NavPage(it.id, it.label, it.icon) }, section.id,
                    onSelect = { sectionId = it.id; pageId = null }, underTopChrome = false,
                )
                val levels = listOf(section.pages) + chain.dropLast(1).map { it.pages }
                levels.forEachIndexed { level, siblings ->
                    if (siblings.size > 1) {
                        if (level == 0 && section.rows == SecondRowMode.ManyRows) {
                            NavBarTopSecondRows(
                                section, chain.getOrNull(0)?.id, onSelect = select, underTopChrome = false,
                                onGroupIndex = { g -> (repoGroup.isNotBlank() && g.id == repoGroup).also { if (it) fullTree = true } },
                            )
                        } else NavBarTopSecondRow(siblings, chain.getOrNull(level)?.id, onSelect = select, underTopChrome = false)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().fleetPage(page.id)) {
                    val path = pagePath(section.id, chain, page.id)
                    key(path) { PageBody(platform, nav, path, "${section.label} > ${page.label}") }
                    if (fullTree) Column(Modifier.fillMaxSize().background(MeColors.bg)) {
                        TextButton(onClick = { fullTree = false }) { Text(fleetString("repo_tree_close"), color = MeColors.primary) }
                        WebRepoTree(platform, null)
                    }
                }
            }
            }
        }
    }
}

private fun repoTree(platform: AppPlatform): RepoTreeConfig? =
    platform.docs.document("repo_tree.json")?.let { RepoTreeConfig.parse(parseJson(it) as JsonObject) }

/** A file served beside the app, drawn once it is read; a failed read says which file and why. */
@Composable
private fun Fetched(platform: AppPlatform, file: String, content: @Composable (String) -> Unit) {
    var text by remember(file) { mutableStateOf<String?>(null) }
    var why by remember(file) { mutableStateOf("") }
    LaunchedEffect(file) {
        val r = platform.http.send(FleetRequest(file))
        if (r.ok) text = r.body else why = "$file: " + if (r.code < 0) r.body else "HTTP ${r.code}"
    }
    val t = text
    if (t != null) content(t) else if (why.isNotEmpty()) Text("Could not load this page: $why", Modifier.padding(16.dp), color = MeColors.textDim, fontSize = 13.sp)
}

/** The repository tree in the browser: the same outline; a leaf opens its repository's page, the open set stays in this browser. */
@Composable
private fun WebRepoTree(platform: AppPlatform, area: String?) {
    val config = remember { repoTree(platform) } ?: return
    val kv = remember { platform.kv("repo_tree") }
    Fetched(platform, "repos/${config.outlineAsset}") { text ->
        val outline = remember(text) { RepoOutline.parse(text) }
        val roots = if (area == null) config.shown(outline) else config.area(outline, area)?.children.orEmpty()
        key(area) {
            RepoTreeView(
                roots,
                load = { kv.getString("expanded").orEmpty().split(',').filter { it.isNotEmpty() }.toSet() },
                save = { kv.putString("expanded", it.joinToString(",")) },
                onOpen = { platform.actions.openUrl(it.url) },
            )
        }
    }
}

private fun leaves(pages: List<NavPage>): List<String> = pages.flatMap { if (it.pages.isEmpty()) listOf(it.id) else leaves(it.pages) }

/** A page's content file path under ui/: the section, then the chain of tabs down to the page. */
internal fun pagePath(section: String, chain: List<NavPage>, page: String): String = (listOf(section) + chain.map { it.id }.ifEmpty { listOf(page) }).joinToString("/")

/** A page's content file: the vault rows' pages are documents of the build, every other one is fetched from beside the app. */
@Composable
private fun PageBody(platform: AppPlatform, nav: NavDecl, path: String, title: String) {
    var stack by remember { mutableStateOf(platform.docs.document("page:$path")) }
    var why by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (stack == null) {
            val r = platform.http.send(FleetRequest("ui/$path.json"))
            if (r.ok) stack = r.body else why = "ui/$path.json: " + if (r.code < 0) r.body else "HTTP ${r.code}"
        }
    }
    val text = stack
    if (text == null) {
        if (why.isNotEmpty()) Text("Could not load this page: $why", Modifier.padding(16.dp), color = MeColors.textDim, fontSize = 13.sp)
        return
    }
    val phoneOnly = remember { unavailableReasons(platform.docs.require("unavailable.json")) }[path.substringAfterLast('/')]
    val blocks = remember(text) { (parseJson(text) as JsonArray).filterIsInstance<JsonObject>() }
    val single = blocks.singleOrNull()?.takeIf { it.str("kind") == "fragment" }
    when (single?.str("id")) {
        // the health and due-diligence records hand the owner's values to their bundled page: not shared code yet
        "web" -> if (single.str("inject").isNotEmpty()) NotInWeb(title, path) else {
            val rules = remember { embedRules(platform.docs.require("lnktree_cache.json")) }
            val refused = remember { (parseJson(platform.docs.require("frame_refused.json")) as JsonArray).map { it.text } }
            EmbedPage(platform, remember { Embed.of(single, rules) }, refused)
        }
        "heritage" -> WebHeritage(platform)
        // #2538 the browser draws the hub's portfolio page (its `url`), as Personal did before it became a hub
        "pers_hub" -> {
            val rules = remember { embedRules(platform.docs.require("lnktree_cache.json")) }
            val refused = remember { (parseJson(platform.docs.require("frame_refused.json")) as JsonArray).map { it.text } }
            EmbedPage(platform, remember { Embed.of(single, rules) }, refused)
        }
        "money" -> WebMoney(platform, path.substringBefore('/'), path.substringAfterLast('/'))
        "health_full" -> WebHealth(platform, webFiles, path.substringAfterLast('/'))
        "repo_tree" -> WebRepoTree(platform, single.str("area"))
        // #2529 the Wallet's own cards over its public declaration: the browser has no private data to add
        "wallet_scroll" -> WebWalletScroll(platform, single.str("page"))
        "vault_page" -> SignedOut(single.str("title"), single.str("body"), "your vault's folders")
        "secrets_scroll" -> SignedOut(title, path, "your secrets export")
        // the calendar engine is an Android library app: the views are drawn, and say that nothing was read
        "tasks" -> {
            val open = single.str("open")
            val label = fleetString("tasks_open_external").replace("%1\$s", open.removePrefix("extapp:").substringBefore('/'))
            TasksContent(emptyList(), CAL_ENGINE_NOTICE, openTarget = open, openLabel = label, nothing = "Not read in the browser")
        }
        "agenda" -> Column(Modifier.padding(16.dp)) { AgendaNotice(title, CAL_ENGINE_NOTICE) }
        // the named page of another section: its file sits under its containers' folders, as on the phone
        "hosted_page" -> {
            val (host, id) = single.str("section") to single.str("page")
            PageBody(platform, nav, pagePath(host, nav.section(host)?.path(id).orEmpty(), id), title)
        }
        null -> Blocks(platform, blocks, title, phoneOnly, remember { nav.section("inventory")?.let { sec -> leaves(sec.pages) }.orEmpty() })
        else -> {
            val reads = SIGNED_OUT_FRAGMENTS[single.str("id")]
            when {
                phoneOnly != null -> KitUnavailable(title, phoneOnly)
                reads != null -> SignedOut(title, path, reads)
                else -> NotInWeb(title, path)
            }
        }
    }
}

private const val CAL_ENGINE_NOTICE =
    "Events and tasks come from the calendar engine, an app on the phone, so the browser reads none. Open this page in Cloud Me on Android."

/** build.json::web.unavailable as page id to reason: the pages that are the phone itself, with why. */
internal fun unavailableReasons(declared: String): Map<String, String> =
    (parseJson(declared) as JsonArray).filterIsInstance<JsonObject>().associate { it.str("page") to it.str("reason") }

internal fun embedRules(lnktreeCache: String): List<EmbedUrl.Rule> =
    ((parseJson(lnktreeCache) as JsonObject)["embed_query"] as? JsonObject)?.objs("rules").orEmpty().map { EmbedUrl.Rule(it.str("prefix"), it.str("param"), it.str("value")) }

@Composable
private fun Blocks(platform: AppPlatform, blocks: List<JsonObject>, title: String, phoneOnly: String?, inventoryPages: List<String>) {
    StackColumn(Modifier.fillMaxSize().verticalScroll(remember(blocks) { ScrollState(0) })) {
        if (blocks.isEmpty()) NoteCard("Nothing here yet", "")
        blocks.forEach { o ->
            when (o.str("kind")) {
                in SHARED_BLOCK_KINDS -> SharedBlock(o)
                "ledger" -> key(o.str("title"), o.str("store")) {
                    if (o.str("view") == "done_plan") ExperiencesView(o, remember { webLedgers(platform) }) else WebLedger(platform, o, inventoryPages)
                }
                // #2514 the browser has no sign-in (#2494): the card draws its public values
                "vcard" -> {
                    val card = remember(o) { platform.docs.require(VCards.ASSET).let { VCards.parse(it, null) + VCards.ids(it, null) }.firstOrNull { it.id == o.str("id") } }
                    if (card != null) VCardView(card, notice = if (card.identity == null) "Phone, address and birthday show in Cloud Me on Android: the browser has no sign-in." else "The phone shows in Cloud Me on Android: the browser has no sign-in.")
                }
                "qr_links" -> {
                    Titles(o)
                    WebQrLinks(platform, o)
                }
                // a gated screen that shares its page with other blocks (Memory under its note)
                "fragment" -> when {
                    phoneOnly != null -> KitUnavailable(title, phoneOnly)
                    else -> SIGNED_OUT_FRAGMENTS[o.str("id")]?.let { SignedOut(title, o.str("id"), it) } ?: NotInWeb(title, o.str("id"))
                }
                else -> NotInWeb(title, o.str("kind"))
            }
        }
    }
}

/** The Websites cards in the browser: Open is a new tab, Copy the clipboard, Download the code as a PNG file. */
@Composable
private fun WebQrLinks(platform: AppPlatform, block: JsonObject) {
    var links by remember { mutableStateOf<List<JsonObject>?>(null) }
    LaunchedEffect(Unit) {
        val r = platform.http.send(FleetRequest("web/me-links.json"))
        if (r.ok) links = (parseJson(r.body) as JsonObject).objs("entries")
    }
    val byId = links?.associateBy { it.str("id") } ?: return
    val items = block.objs("items").filter { it.str("link").isNotBlank() }.map {
        val e = byId[it.str("link")]
        QrItem(it.str("link"), it.str("label").ifBlank { e?.str("label")?.ifBlank { null } ?: it.str("link") }, e?.str("url").orEmpty())
    }
    val copied = fleetString("qr_copied")
    QrCards(
        items,
        QrActions(
            open = { platform.actions.openUrl(it.url); null },
            copy = { platform.actions.copy(it.label, it.url); copied },
            save = { webSavePng(QrCode.matrix(it.url), "qr-" + it.id + ".png") },
        ),
    )
}

/** Heritage in the browser: the published tree is fetched with no credential; edits stay in this browser. */
@Composable
private fun WebHeritage(platform: AppPlatform) {
    val kv = remember { platform.kv("heritage") }
    val source = remember {
        val url = ((parseJson(platform.docs.require("heritage.json")) as JsonArray).first() as JsonObject).str("url")
        HeritageSource(
            cached = { kv.getString("published") },
            fetch = { heritageFetch(url, { platform.http.send(FleetRequest(it, anonymous = true)) }) },
            keep = { kv.putString("published", it) },
        )
    }
    var incoming by remember { mutableStateOf<HeritageIncoming?>(null) }
    HeritageScreen(
        stored = { kv.getString("tree") },
        save = { kv.putString("tree", it) },
        pick = { toEditor -> webFiles?.pick?.invoke { text -> incoming = HeritageIncoming(text, toEditor) } },
        export = { webFiles?.save?.invoke("family-tree.json", it) },
        incoming = incoming,
        source = source,
    )
}

/** A page whose rows need the owner's sign-in: said plainly, with what it reads, and no row is drawn. */
@Composable
private fun SignedOut(title: String, what: String, reads: String) {
    Column(Modifier.padding(16.dp)) {
        Text(title, color = MeColors.text, fontSize = 17.sp)
        Text("Signed out. This page reads $reads, which needs the Cloud Me web sign-in (not built yet). Open it in Cloud Me on Android.",
            Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 13.sp)
        Text(what, Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 11.sp)
    }
}

/** A page or block whose screen is not shared code yet: said plainly, never stand-in content. */
@Composable
private fun NotInWeb(title: String, what: String) {
    Column(Modifier.padding(16.dp)) {
        Text(title, color = MeColors.text, fontSize = 17.sp)
        Text("Not in the web build yet: this page is still Android code. Open it in Cloud Me on Android.",
            Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 13.sp)
        Text(what, Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 11.sp)
    }
}
