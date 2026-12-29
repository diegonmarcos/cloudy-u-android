package com.diegonmarcos.cloudbrowser.sites

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.diegonmarcos.cloudbrowser.webagent.WebAgentRuntime
import com.diegonmarcos.cloudbrowser.webagent.WebAgentConsent
import com.diegonmarcos.cloudbrowser.webagent.WebJob
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private fun org.json.JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }

/** Headless Browsers: one operations card per ui.domains.headless service; every declared field is shown, long values wrap. */
@Composable
internal fun HeadlessPage(d: JSONObject, t: (String) -> String, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    val rows = d.optJSONArray("headless").objects()
    LazyColumn(Modifier.fillMaxSize().testTag("domains:headless")) {
        item { KitStoreRowLine { KitStoreCaption("${rows.size} ${t("services")}", color = p.textSecondary) } }
        items(rows, key = { it.optString("id") }) { s ->
            val id = s.optString("id")
            ServiceCard("domains:headless", id, s, listOf("engine", "proxy", "stealth", "output"), t, p, onOpen)
        }
    }
}

/** The card both pages draw: name, service, tagline, the stack as a label/value table, the note, the link with Open and Copy. */
@Composable
private fun ServiceCard(
    tag: String, id: String, s: JSONObject, keys: List<String>, t: (String) -> String, p: KitPalette, onOpen: (String) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val clip = LocalClipboardManager.current
    val link = s.optJSONObject("link")
    val stack = s.optJSONObject("stack")
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)
        .border(KitDensity.rule, p.hairline, RoundedCornerShape(KitDensity.corner)).testTag("$tag:$id")) {
        KitStoreRowLine {
            KitStoreName(s.optString("title"), Modifier.weight(1f), p.textPrimary)
            s.optString("service").takeIf { it.isNotEmpty() }?.let { KitStoreCaption(it, color = p.accent, mono = true) }
        }
        Wrapped(s.optString("tagline"), p.textSecondary)
        KitStoreRowLine { KitStoreCaption(t("stack").uppercase(), color = p.textSecondary) }
        for (k in keys) stack?.optString(k)?.takeIf { it.isNotEmpty() }?.let { Field(t(k), it, p) }
        s.optString("note").takeIf { it.isNotEmpty() }?.let { Wrapped(it, p.textSecondary) }
        if (link != null) {
            KitStoreRowLine(Modifier.testTag("$tag:link:$id"), onClick = { onOpen(link.optString("url")) }) {
                Column(Modifier.weight(1f)) {
                    KitStoreName(t("link") + ": " + link.optString("label"), color = p.accent)
                    Text(link.optString("url"), color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
                    link.optString("detail").takeIf { it.isNotEmpty() }?.let { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
                }
                KitStoreQuick(t("copy"), KitStoreRow.BLUE_FILL, Modifier.testTag("$tag:copy:$id")) { clip.setText(AnnotatedString(link.optString("url"))) }
                Spacer(Modifier.width(KitStoreRow.gap))
                KitStoreQuick(t("open"), KitStoreRow.BLUE_FILL, Modifier.testTag("$tag:open:$id")) { onOpen(link.optString("url")) }
            }
        }
        extra()
    }
}

@Composable
private fun Wrapped(text: String, color: androidx.compose.ui.graphics.Color) =
    Text(text, color = color, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight))

@Composable
private fun Field(label: String, value: String, p: KitPalette) {
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) {
        Text(label, color = p.textSecondary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.22f))
        Text(value, color = p.textPrimary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(0.78f))
    }
}

/**
 * #2261 Domains > WebView: one card per ui.domains.webview engine (what it drives, its IPC endpoint and methods, its limits) with its
 * goal console: start address, goal, Run / Stop, the steps, the answer and the last picture of the page. [run] is the same call the
 * IPC doors make ([WebAgentRuntime.call]).
 */
@Composable
internal fun WebViewPage(
    d: JSONObject, t: (String) -> String, onOpen: (String) -> Unit,
    run: ((engine: String, method: String, args: JSONObject) -> JSONObject)? = null,
) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val web = d.optJSONObject("webview") ?: JSONObject()
    val engines = web.optJSONArray("engines").objects()
    val call = run ?: { e: String, m: String, a: JSONObject -> WebAgentRuntime.get(ctx).call(e, m, a) }
    val methods = web.optJSONArray("methods").let { a -> (0 until (a?.length() ?: 0)).joinToString(", ") { a!!.optString(it) } }
    LazyColumn(Modifier.fillMaxSize().testTag("domains:webview")) {
        item {
            KitStoreRowLine {
                KitStoreCaption("${engines.size} ${t("engines")} · ${t("model")}: ${web.optString("model")} · ${web.optInt("max_steps")} ${t("max_steps")} · " +
                    "${web.optLong("deadline_ms") / 1000}s ${t("deadline")}", color = p.textSecondary)
            }
        }
        items(engines, key = { it.optString("id") }) { s ->
            val id = s.optString("id")
            ServiceCard("domains:webview", id, s, listOf("drive", "sees", "acts", "model", "scope"), t, p, onOpen) {
                Field(t("ipc"), "content://${ctx.packageName}.$id", p)
                Field(t("methods"), methods, p)
                GoalConsole(id, t, p, call)
            }
        }
    }
}

@Composable
private fun GoalConsole(engine: String, t: (String) -> String, p: KitPalette, call: (String, String, JSONObject) -> JSONObject) {
    var url by rememberSaveable { mutableStateOf("") }
    var goal by rememberSaveable { mutableStateOf("") }
    var job by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val running = job?.optString("state") == WebJob.RUNNING
    // #2476 the agent sends a picture of its page to the model: only with the user's consent. The first refused goal opens the
    // engine's consent screen (first-use prompt); the row below is the same screen as the setting, showing the real state.
    val ctx = LocalContext.current
    var consent by remember { mutableStateOf<Boolean?>(null) }
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused // back from the consent screen: read again
    LaunchedEffect(job?.optString("state"), focused) {
        consent = withContext(Dispatchers.IO) { runCatching { WebAgentConsent.granted(ctx) }.getOrNull() }
    }
    LaunchedEffect(job?.optString("id"), job?.optString("state")) {
        if (job?.optString("error").orEmpty().contains(WebAgentConsent.REFUSED)) { error = t("need_consent"); WebAgentConsent.open(ctx) }
    }
    KitStoreRowLine {
        KitStoreCaption(t("consent_row") + " · " + t(when (consent) { true -> "consent_on"; false -> "consent_off"; null -> "consent_unknown" }), Modifier.weight(1f), p.textSecondary)
        KitStoreQuick(t("consent_manage"), KitStoreRow.BLUE_FILL, Modifier.testTag("domains:webview:consent:$engine")) { WebAgentConsent.open(ctx) }
    }
    LaunchedEffect(job?.optString("id"), running) {
        while (running) {
            delay(1_000)
            val r = withContext(Dispatchers.IO) { call(engine, "status", JSONObject().put("id", job?.optString("id"))) }
            r.optJSONArray("jobs").objects().firstOrNull()?.let { job = it }
        }
    }
    TextField(url, { url = it }, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag("domains:webview:url:$engine"),
        label = { Text(t("start_url")) }, singleLine = true)
    TextField(goal, { goal = it }, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag("domains:webview:goal:$engine"),
        label = { Text(t("goal")) })
    KitStoreRowLine {
        KitStoreCaption(job?.let { t(it.optString("state")) + " · " + it.optString("goal") } ?: t("no_jobs"), Modifier.weight(1f), p.textSecondary)
        KitStoreQuick(t("run"), KitStoreRow.BLUE_FILL, Modifier.testTag("domains:webview:run:$engine")) {
            if (goal.isBlank()) error = t("need_goal") else if (!running) {
                error = ""
                val args = JSONObject().put("goal", goal).put("wait_ms", 0)
                if (url.isNotBlank()) args.put("url", url.trim())
                scope.launch {
                    val r = withContext(Dispatchers.IO) { call(engine, "run_goal", args) }
                    if (r.optBoolean("ok")) job = r.optJSONObject("job") else error = r.optString("error")
                }
            }
        }
        Spacer(Modifier.width(KitStoreRow.gap))
        KitStoreQuick(t("stop"), KitStoreRow.BAD, Modifier.testTag("domains:webview:stop:$engine")) {
            scope.launch { withContext(Dispatchers.IO) { call(engine, "stop", JSONObject()) } }
        }
    }
    if (error.isNotEmpty()) Wrapped(error, KitStoreRow.BAD)
    val j = job ?: return
    j.optJSONArray("steps")?.let { steps ->
        if (steps.length() > 0) KitStoreRowLine { KitStoreCaption(t("steps").uppercase(), color = p.textSecondary) }
        for (i in 0 until steps.length()) Wrapped("${i + 1}. ${steps.optString(i)}", p.textPrimary)
    }
    j.optString("answer").takeIf { it.isNotEmpty() }?.let { Field(t("answer"), it, p) }
    j.optString("error").takeIf { it.isNotEmpty() }?.let { Wrapped(it, KitStoreRow.BAD) }
    val shot = j.optString("screenshot")
    if (shot.isNotEmpty()) {
        val bmp = remember(shot) { runCatching { Base64.decode(shot, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull() }
        if (bmp != null) Image(bmp.asImageBitmap(), t("last_shot"), Modifier.fillMaxWidth().padding(KitStoreRow.padH), contentScale = ContentScale.FillWidth)
    }
}
