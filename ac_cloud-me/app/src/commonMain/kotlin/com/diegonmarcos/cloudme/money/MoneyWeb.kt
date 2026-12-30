package com.diegonmarcos.cloudme.money

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors
import com.diegonmarcos.cloudme.objs
import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.cloudme.webFiles
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * The browser's side of the Money page: the documents served beside the app, this browser's storage and file picker, and the declared
 * public sources only (a fleet service needs the phone's endpoints and bearer, so it is not asked here).
 */
internal class WebMoneyHost(private val platform: AppPlatform, private val assets: Map<String, String>) : MoneyHost {
    private val kv = platform.kv("money")

    override fun asset(name: String): String = assets.getValue(name)
    override fun read(name: String): String? = kv.getString(name)
    override fun write(name: String, text: String) {
        kv.putString(name, text)
        kv.putString("at:$name", FleetClock.nowMs().toString())
    }
    override fun remove(name: String) {
        kv.remove(name)
        kv.remove("at:$name")
    }
    override fun ageMs(name: String): Long? = if (read(name) == null) null else kv.getString("at:$name")?.toLongOrNull()?.let { FleetClock.nowMs() - it }

    override suspend fun fetch(source: MarketSource, args: Map<String, String>): String? {
        if (source.service.isNotEmpty()) return null
        val url = args.entries.fold(source.url) { acc, (k, v) -> acc.replace("{$k}", encoded(v)) }
        val reply = platform.http.send(FleetRequest(url, anonymous = true))
        return if (reply.ok) reply.body else null
    }

    private fun encoded(v: String): String = v.encodeToByteArray().joinToString("") { b ->
        val c = b.toInt().toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._") c.toString() else "%" + (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
    }

    override fun today(): FleetDate = FleetDate.now()

    @Composable override fun openFile(onDone: (Result<String>) -> Unit): () -> Unit {
        val done by rememberUpdatedState(onDone)
        return { webFiles?.pick?.invoke { text -> if (text != null) done(Result.success(text)) } }
    }

    @Composable override fun saveFile(content: () -> String, onDone: (Result<Unit>) -> Unit): (name: String) -> Unit {
        val text by rememberUpdatedState(content)
        val done by rememberUpdatedState(onDone)
        return { name -> done(runCatching { webFiles?.save?.invoke(name, text()) ?: error("no file download here") }) }
    }
}

/** Trackers > Money in the browser: the same page over the documents the build serves. */
@Composable
internal fun WebMoney(platform: AppPlatform, sectionId: String, tab: String) {
    val details = remember {
        // ui.sections[].details are not in sections.json (the APK reads them from details.json, so does the page)
        (parseJson(platform.docs.require("details.json")) as JsonObject).objs(sectionId).filter { it.str("tab") == tab }
    }
    var loaded by remember { mutableStateOf<Pair<WebMoneyHost, MoneyNotice>?>(null) }
    var why by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        suspend fun served(file: String): String? {
            val r = platform.http.send(FleetRequest(file))
            if (!r.ok) why = "$file: " + if (r.code < 0) r.body else "HTTP ${r.code}"
            return if (r.ok) r.body else null
        }
        val assets = HashMap<String, String>()
        for (name in listOf(MoneyDecl.ASSET, Sample.ASSET, MoneyBook.MOCK)) assets[name] = served("web/$name") ?: return@LaunchedEffect
        val analytics = details.first { it.str("id") == "trk-money-analytics" }
        val note = served("ui/$sectionId/${analytics.str("file")}.json") ?: return@LaunchedEffect
        val first = (parseJson(note) as JsonArray).filterIsInstance<JsonObject>().first()
        loaded = WebMoneyHost(platform, assets) to MoneyNotice(first.str("title"), first.str("body"))
    }
    val ready = loaded
    if (ready != null) MoneyBoard(ready.first, details.map { MoneyView(it.str("id"), it.str("label")) }, ready.second, null)
    else if (why.isNotEmpty()) Text("Could not load this page: $why", Modifier.padding(16.dp), color = MeColors.textDim, fontSize = 13.sp)
}
