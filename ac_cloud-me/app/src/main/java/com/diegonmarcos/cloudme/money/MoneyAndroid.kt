package com.diegonmarcos.cloudme.money

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudme.LocalProfileDetailRequest
import com.diegonmarcos.cloudme.Sections
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.fleetendpoints.android.FleetHttpInstall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

/** The phone's side of the Money page: the APK's assets, the app's files, the fleet transport and the system file picker. */
private class AndroidMoneyHost(private val ctx: Context) : MoneyHost {
    private fun file(name: String) = File(File(ctx.filesDir, "money").apply { mkdirs() }, name)

    override fun asset(name: String): String = ctx.assets.open(name).bufferedReader().use { it.readText() }
    override fun read(name: String): String? = file(name).takeIf { it.isFile }?.readText()
    override fun write(name: String, text: String) = file(name).writeText(text)
    override fun remove(name: String) { file(name).delete() }
    override fun ageMs(name: String): Long? = file(name).takeIf { it.isFile }?.let { System.currentTimeMillis() - it.lastModified() }
    override suspend fun fetch(source: MarketSource, args: Map<String, String>): String? = withContext(Dispatchers.IO) { MoneyStore.fetch(ctx, source, args) }
    override fun today(): FleetDate = FleetDate.parse(LocalDate.now().toString())

    @Composable override fun openFile(onDone: (Result<String>) -> Unit): () -> Unit {
        val done by rememberUpdatedState(onDone)
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) done(runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } })
        }
        return { pick.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) }
    }

    @Composable override fun saveFile(content: () -> String, onDone: (Result<Unit>) -> Unit): (name: String) -> Unit {
        val text by rememberUpdatedState(content)
        val done by rememberUpdatedState(onDone)
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
            if (uri != null) done(runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text()) } })
        }
        return { save.launch(it) }
    }
}

/** The page's store on this phone: [MoneyBook] over the app's files and assets. */
object MoneyStore {
    private fun book(ctx: Context) = MoneyBook(AndroidMoneyHost(ctx))

    fun sample(ctx: Context): Sample = book(ctx).sample()
    fun decl(ctx: Context): MoneyDecl = book(ctx).decl()
    fun payments(ctx: Context): Pair<List<Tx>, Boolean> = book(ctx).payments()
    fun importStatement(ctx: Context, text: String): String = book(ctx).importStatement(text)
    fun importPositions(ctx: Context, decl: MoneyDecl, text: String): String = book(ctx).importPositions(decl, text)

    /** One GET of a source; null when it did not answer. A test hands in its own. */
    @Volatile var fetch: (Context, MarketSource, Map<String, String>) -> String? = ::get

    private fun get(ctx: Context, s: MarketSource, args: Map<String, String>): String? {
        fun fill(t: String) = args.entries.fold(t) { acc, (k, v) -> acc.replace("{$k}", URLEncoder.encode(v, "UTF-8")) }
        return runCatching {
            if (s.service.isEmpty()) plain(fill(s.url)) else fleet(ctx, s.service, fill(s.path))
        }.getOrNull()
    }

    /** A fleet service's route: its address is the one Cloud Account publishes, mesh or public by the shared transport. */
    private fun fleet(ctx: Context, service: String, path: String): String? {
        val pulled = FleetEndpointsClient.pull(ctx.applicationContext) as? FleetEndpointsClient.Outcome.Pulled ?: return null
        val svc = pulled.published.entries.firstOrNull { it.service == service } ?: return null
        FleetHttpInstall.install()
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        val url = svc.public.ifEmpty { svc.mesh }.trimEnd('/') + path
        val reply = FleetHttpSeam.exchange("GET", url, mapOf("Accept" to "application/json"), null, 8_000, 20_000) ?: return plain(url)
        return if (reply.code in 200..299) reply.body else null
    }

    private fun plain(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 20_000
        return try {
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    }
}

/** The Money tab of section [sectionId] on the phone: the declared details are the page's words, Analytics' file its sample notice. */
@Composable
fun MoneyPage(sectionId: String, tab: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val details = remember(sectionId, tab) { Sections.details(ctx, sectionId).filter { it.tab == tab } }
    val host = remember { AndroidMoneyHost(ctx) }
    val notice = remember(sectionId, tab) {
        Sections.detailStack(ctx, sectionId, details.first { it.id == "trk-money-analytics" }).optJSONObject(0)
            .let { MoneyNotice(it?.optString("title").orEmpty(), it?.optString("body").orEmpty()) }
    }
    MoneyBoard(host, details.map { MoneyView(it.id, it.label) }, notice, LocalProfileDetailRequest.current, modifier)
}
