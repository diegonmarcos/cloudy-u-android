package app.sterna.web

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.sterna.ui.rss.AlertsRoute
import app.sterna.ui.rss.RssHost
import app.sterna.ui.tags.SenderFolder
import app.sterna.ui.tags.SenderNav
import app.sterna.ui.tags.TagPages
import app.sterna.ui.tags.TagPick
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.superapp.bottomnav.NavPage

/**
 * #2490 the web pages of Cloud Mail: the same declaration the phone draws (build.json::ui), the same folder rules (TagPages,
 * SenderNav), mail read from the fleet's JMAP server at runtime. What a browser cannot do says so and why.
 */
@Composable
internal fun WebShell(platform: AppPlatform, start: String?) {
    val nav = remember {
        WebNav.parse(platform.docs.require("ui.sections"), platform.docs.require("ui.bottom_nav"), platform.docs.require("ui.default_section"))
            .also { RssHost.web = platform.docs.require("rss_host") }
    }
    var pageId by remember { mutableStateOf(start ?: nav.section(nav.default).pages.first().id) }
    var folders by remember { mutableStateOf(emptyList<SenderFolder>()) }
    // #2488 the Sender page's chips come from the server's declared tree once it is read
    val sender = if (folders.isEmpty()) nav.section(TagPages.SENDER.section) else SenderNav.section(nav.section(TagPages.SENDER.section), folders, nav.rowLabels)
    val senderChip = sender.pages.any { it.id == pageId }
    val section = if (senderChip) sender else nav.sectionOf(pageId)
    val page = section.pages.firstOrNull { it.id == pageId } ?: section.pages.first()

    fun open(id: String) { pageId = id }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = MailMetrics.s8)) {
                nav.sections.filter { it.id !in nav.bar }.forEach { s ->
                    TextButton(onClick = { open(s.pages.first().id) }) { Text(s.label) }
                }
            }
            Text(
                "${section.label} · ${page.label}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8),
            )
            val rows = section.groups.map { it.label to it.pages }.ifEmpty { listOf(section.label to section.pages) }
            if (section.pages.size > 1) {
                rows.forEach { (label, pages) -> PageRow(label, pages, page.id, ::open) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                WebPage(platform, section.id, page, folders, { if (it != folders) folders = it }, ::open)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceEvenly) {
                nav.bar.forEach { id ->
                    val s = nav.section(id)
                    FilterChip(selected = s.id == section.id, onClick = { open(s.pages.first().id) }, label = { Text(s.label) })
                }
            }
        }
    }
}

@Composable
private fun PageRow(label: String, pages: List<NavPage>, selected: String, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = MailMetrics.s16)) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = MailMetrics.s8, top = MailMetrics.s8))
        pages.forEach { p -> FilterChip(selected = p.id == selected, onClick = { onOpen(p.id) }, label = { Text(p.label) }) }
    }
}

@Composable
private fun WebPage(
    platform: AppPlatform,
    sectionId: String,
    page: NavPage,
    folders: List<SenderFolder>,
    onFolders: (List<SenderFolder>) -> Unit,
    onOpen: (String) -> Unit,
) {
    val server = remember { "https://" + platform.docs.require("jmap_host") }
    val tags = TagPages.of(sectionId)
    when {
        sectionId == "sender" -> WebMailPage(platform, page.id, WebMailbox.Tagged(TagPick.Tags(SenderNav.codesOf(page.id))), server, onFolders)
        tags != null -> {
            val pick = requireNotNull(tags.option(page.id)?.pick as? TagPick.Tags) { "page ${page.id} selects no folder" }
            WebMailPage(platform, page.id, WebMailbox.Tagged(pick), server, onFolders)
        }
        page.id == "inbox" -> WebMailPage(platform, page.id, WebMailbox.Inbox, server, onFolders)
        page.id == "rss" -> AlertsRoute(platform, Modifier.fillMaxSize())
        page.id == "home" -> Notice("Cloud Mail on the web reads your mail, folders and alert feeds.") {
            Button(onClick = { onOpen("webmail") }) { Text("Webmail") }
            Button(onClick = { onOpen("inbox") }) { Text("Inbox") }
            Button(onClick = { onOpen("rss") }) { Text("Alerts") }
        }
        page.id == "webmail" -> Notice("The fleet's webmail is its own web app, in its own container.") {
            Button(onClick = { platform.actions.openUrl("https://" + platform.docs.require("webmail_host")) }) { Text("Open webmail") }
        }
        page.action.startsWith("launch:") -> Notice(
            "Needs the phone: ${page.label} hands off to the installed app ${page.action.removePrefix("launch:")}; a web page cannot start an Android app.",
        ) {}
        else -> Notice(
            "Needs the phone: ${page.label}. Mail Intelligence is served over the mesh only and its OpenRouter key is held by the " +
                "Decisions Engine on the phone, so a public web page cannot read or change it.",
        ) {}
    }
}

@Composable
private fun Notice(text: String, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(MailMetrics.s16), verticalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
        Text(text)
        actions()
    }
}
