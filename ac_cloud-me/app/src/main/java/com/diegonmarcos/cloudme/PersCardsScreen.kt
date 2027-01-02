package com.diegonmarcos.cloudme

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import org.json.JSONObject
import java.time.LocalDate

/** #2538 Pers > Personal Cards: the toolbar over the A4 pages of [PersCards] (a static document: no script, no network). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersCardsScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf(PersCards.Scope.ALL) }
    var fit by remember { mutableIntStateOf(0) }
    val css = remember { ctx.assets.open("pers-cards.css").bufferedReader().use { it.readText() } }
    val full = remember(decl) {
        val snapshot = JSONObject(ctx.assets.open("personal-portfolio.json").bufferedReader().use { it.readText() })
        val ledgers = LedgerStore.load(ctx, LedgerStore.EXP)
        PersCards.doc(decl, snapshot, LocalDate.now().toString()) { tab -> ledgers.rows("${tab}_done").size to ledgers.rows("${tab}_todo").size }
    }
    val doc = remember(full, query, scope) { PersCards.filtered(full, query, scope) }

    fun write(uri: Uri?, content: String) {
        if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(content) } }
            .onFailure { android.widget.Toast.makeText(ctx, "Not saved: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
    }
    val csvFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { write(it, PersCards.csv(doc)) }
    val htmlFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { write(it, PersCards.html(doc, css)) }

    Column(modifier.fillMaxSize().background(MeColors.bg)) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(120.dp).clip(RoundedCornerShape(6.dp)).background(MeColors.surface).border(1.dp, MeColors.outline, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 4.dp)) {
                if (query.isEmpty()) Text("Filter rows", color = MeColors.textDim, fontSize = 11.sp)
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("pers-cards-filter"), singleLine = true,
                    textStyle = TextStyle(color = MeColors.text, fontSize = 11.sp), cursorBrush = SolidColor(MeColors.primary))
            }
            PersCards.Scope.values().forEach { s -> Chip(s.label, on = s == scope) { scope = s } }
            Chip("Copy") {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Personal Cards", PersCards.text(doc)))
            }
            Chip("CSV") { csvFile.launch("personal-cards.csv") }
            Chip("HTML A4") { htmlFile.launch("personal-cards-a4.html") }
            Chip("Fit width") { fit++ }
        }
        val screen = remember(doc) { PersCards.screenHtml(doc, css) }
        // #2042 the pages' scroll feeds the shell's one hide-on-scroll chrome, like every embedded page
        val collapse = com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse.current
        // a new view per Fit width: the overview zoom is the width fit
        key(fit) {
            AndroidView(
                // #1371 built by libs:web-core: our own static document, so UNTRUSTED_HTML (no JS, no storage or files, pinch zoom)
                factory = {
                    CloudWeb.create(it, WebProfile.UNTRUSTED_HTML).apply {
                        setBackgroundColor(android.graphics.Color.parseColor("#07030d"))
                        com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(this, collapse)
                    }
                },
                update = { v -> com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(v, collapse); if (v.tag != screen) { v.tag = screen; v.loadDataWithBaseURL(null, screen, "text/html", "utf-8", null) } },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("pers-cards-pages"),
            )
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean = false, click: () -> Unit) {
    Text(label, Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) MeColors.primary else MeColors.surfaceHigh).clickable(onClick = click).padding(horizontal = 7.dp, vertical = 4.dp),
        color = if (on) MeColors.onPrimary else MeColors.text, fontSize = 11.sp)
}
