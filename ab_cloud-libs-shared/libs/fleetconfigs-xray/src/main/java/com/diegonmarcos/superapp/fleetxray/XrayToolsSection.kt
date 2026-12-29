package com.diegonmarcos.superapp.fleetxray

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.fleetconfigs.FleetRemoteTools
import com.diegonmarcos.superapp.fleetxray.export.XrayBundle
import com.diegonmarcos.superapp.fleetxray.export.XrayCollect
import com.diegonmarcos.superapp.fleetxray.export.XrayEntry
import com.diegonmarcos.superapp.fleetxray.export.XrayPart
import com.diegonmarcos.superapp.fleetxray.perf.XrayPerfReport
import com.diegonmarcos.superapp.fleetxray.perf.XrayProfiler
import com.diegonmarcos.superapp.fleetxray.perf.perfDevice
import com.diegonmarcos.superapp.fleetxray.tests.XrayResult
import com.diegonmarcos.superapp.fleetxray.tests.XraySelfTests
import com.diegonmarcos.superapp.fleetxray.tests.XrayState
import com.diegonmarcos.superapp.fleetxray.tests.XrayTests
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of the Export and Run Tests sections (UiAutomator resource ids). */
public object XrayToolsTags {
    public const val EXPORT: String = "fleetxray_export_section"
    public const val TESTS: String = "fleetxray_tests_section"
    public const val SCREEN: String = "fleetxray_screen_section"
    public fun screen(label: String): String = "fleetxray_screen_" + label.lowercase().replace(' ', '_')
    public const val RUN: String = "fleetxray_tests_run"
    public const val SUMMARY: String = "fleetxray_tests_summary"
    public fun save(p: XrayPart): String = "fleetxray_export_save_" + p.id
    public fun share(p: XrayPart): String = "fleetxray_export_share_" + p.id
    public fun result(id: String): String = "fleetxray_test_$id"
}

/** #2271 X-Ray App > Export and Run Tests: drawn on the shared page, and by an app that draws its own X-Ray App page. */
@Composable
public fun XrayToolsSection(dark: Boolean) {
    val c = ThemeBackground.colors(dark)
    Column {
        ScreenCard(c)
        ExportCard(c)
        TestsCard(c)
    }
}

/** #2461 Default configs > Data export: the Export card of X-Ray App as its own page. */
@Composable
internal fun XrayExportPage(dark: Boolean) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("fleetcfg_default_export").padding(10.dp)) { ExportCard(ThemeBackground.colors(dark)) }
}

private fun profileEntries(ctx: Context): List<XrayEntry> {
    val profile = buildProfile(ctx)
    return listOfNotNull(
        XrayBundle.text("profile/xray.md", FleetXrayExport.markdown(profile)),
        XrayBundle.text("profile/xray.html", FleetXrayExport.html(profile)),
        XrayBundle.text("profile/performance.md", XrayPerfReport.markdown(perfDevice(ctx), XrayProfiler.runs(), XrayProfiler.outcomes())),
        XrayTests.last?.let { XrayBundle.text("profile/self-tests.md", it.markdown()) },
    )
}

private fun writeZip(ctx: Context, part: XrayPart, out: OutputStream): Pair<Int, Int> =
    XrayBundle.write(out, "X-Ray export: ${part.label}\npackage: ${ctx.packageName}", XrayCollect.entries(ctx, part) { profileEntries(ctx) })

private fun fileName(ctx: Context, part: XrayPart): String =
    "xray-" + ctx.packageName.substringAfterLast('.') + "-" + part.id + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".zip"

private fun report(n: Pair<Int, Int>): String = "${n.first} files" + if (n.second > 0) ", ${n.second} unreadable (listed in ${XrayBundle.INDEX})" else ""

/** #2300 this app's own screen capture, description and self-actions, beside Export and Run Tests: the Remote Control registry's own tool. */
@Composable
private fun ScreenCard(c: ThemeColors) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tool = remember { FleetRemoteTools.all().first { it.id == FleetRemoteTools.SELF } }
    var status by remember { mutableStateOf("Reading...") }
    var answer by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        status = withContext(Dispatchers.IO) { runCatching { tool.state(ctx).status }.getOrElse { "not available: ${it.message}" } }
    }
    ToolCard("Screen", c, XrayToolsTags.SCREEN) {
        Text("Remote view of this app's own window: $status", color = c.ink, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tool.tests.forEach { (label, run) ->
                ToolButton(label, c, XrayToolsTags.screen(label)) {
                    scope.launch {
                        answer = "Running..."
                        answer = withContext(Dispatchers.IO) { runCatching { run(ctx).text }.getOrElse { "failed: ${it.message}" } }
                    }
                }
            }
        }
        if (answer.isNotEmpty()) Text(answer, color = c.inkDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ExportCard(c: ThemeColors) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(XrayPart.ALL) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val part = saving
        if (uri != null) scope.launch {
            status = "Writing ${part.label}..."
            status = withContext(Dispatchers.IO) {
                runCatching { "Saved ${part.label}: " + report(ctx.contentResolver.openOutputStream(uri, "wt")!!.use { writeZip(ctx, part, it) }) }
                    .getOrElse { "Save failed: ${it.javaClass.simpleName}: ${it.message}" }
            }
        }
    }
    fun share(part: XrayPart) {
        scope.launch {
            status = "Writing ${part.label}..."
            status = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(ctx.cacheDir, XrayCollect.SHARE_DIR).apply { mkdirs() }
                    dir.listFiles().orEmpty().forEach { it.delete() }   // the previous shared zip
                    val zip = File(dir, fileName(ctx, part))
                    val n = zip.outputStream().use { writeZip(ctx, part, it) }
                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fleetxray.files", zip)
                    val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = android.content.ClipData.newRawUri(zip.name, uri)
                    ctx.startActivity(Intent.createChooser(send, zip.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    "Sharing ${part.label}: " + report(n)
                }.getOrElse { "Share failed: ${it.javaClass.simpleName}: ${it.message}" }
            }
        }
    }
    ToolCard("Export", c, XrayToolsTags.EXPORT) {
        Text("Zip files, written from this app's own sandbox (no adb). App Data holds this app's stored sign-ins and tokens: share it only with yourself.", color = c.inkDim, fontSize = 11.sp)
        XrayPart.entries.forEach { p ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.label, Modifier.weight(1f), color = c.ink, fontSize = 12.sp)
                ToolButton("Save", c, XrayToolsTags.save(p)) { saving = p; save.launch(fileName(ctx, p)) }
                ToolButton("Share", c, XrayToolsTags.share(p)) { share(p) }
            }
        }
        if (status.isNotEmpty()) Text(status, color = c.inkDim, fontSize = 11.sp)
    }
}

/** The last Run Tests of this process: it survives leaving and reopening the page. */
private object XrayRun {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val results = mutableStateListOf<XrayResult>()
    val running = mutableStateOf(false)
    val summary = mutableStateOf("")
}

@Composable
private fun TestsCard(c: ThemeColors) {
    val ctx = LocalContext.current
    // #2300 the page walk leaves this screen: the run lives in the process, not in this composition
    val results = remember { XrayRun.results }
    var running by XrayRun.running
    var summary by XrayRun.summary
    val total = remember { XraySelfTests.all().size }
    ToolCard("Run Tests", c, XrayToolsTags.TESTS) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(if (running) "Running..." else "Run Tests", c, XrayToolsTags.RUN) {
                if (!running) {
                    running = true
                    results.clear()
                    XrayRun.scope.launch {
                        summary = XrayTests.run(ctx.applicationContext, XraySelfTests.all()) { results.add(it) }.line()
                        running = false
                    }
                }
            }
            Text(if (running) "${results.size} of $total" else summary.ifEmpty { "$total tests declared, not run yet" },
                Modifier.testTag(XrayToolsTags.SUMMARY), color = c.ink, fontSize = 11.sp)
        }
        results.forEach { r ->
            Column(Modifier.fillMaxWidth().testTag(XrayToolsTags.result(r.id))) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(r.state.name, Modifier.width(52.dp), color = if (r.state == XrayState.PASS) c.accent else if (r.state == XrayState.SKIP) c.inkDim else androidx.compose.ui.graphics.Color(0xFFF85149),
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    Text(r.title, Modifier.weight(1f), color = c.ink, fontSize = 11.sp)
                    Text("${r.wallMs} ms", color = c.inkDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
                if (r.detail.isNotEmpty()) Text(r.detail, Modifier.padding(start = 58.dp), color = c.inkDim, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun ToolCard(title: String, c: ThemeColors, tag: String, body: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag(tag).clip(shape).background(c.tabStrip, shape).border(1.dp, c.islandBorder, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        body()
    }
}

@Composable
private fun ToolButton(label: String, c: ThemeColors, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(label, Modifier.clip(shape).background(c.tabSelected, shape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 5.dp).testTag(tag),
        color = c.onTabSelected, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
}
