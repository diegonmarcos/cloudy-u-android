package com.diegonmarcos.cloudsearch.data

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.Decl
import com.diegonmarcos.cloudsearch.Assistant
import com.diegonmarcos.cloudsearch.KeyStatus
import com.diegonmarcos.cloudsearch.kg.KgAndroid
import com.diegonmarcos.cloudsearch.kg.KgHost
import com.diegonmarcos.cloudsearch.ui.SearchAssistant
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.cloudsearch.SearchServices
import com.diegonmarcos.cloudsearch.ui.SearchState
import com.diegonmarcos.cloudsearch.ui.WebSearchModel
import com.diegonmarcos.cloudsearch.ui.WebSearchPage
import com.diegonmarcos.cloudsearch.core.Cache
import com.diegonmarcos.cloudsearch.core.FleetEndpoint
import com.diegonmarcos.cloudsearch.core.Http
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.cloudsearch.core.UrlHttp
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiHost
import com.diegonmarcos.superapp.modelcatalogue.CatalogueFetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's one set of collaborators, shared by the screens and the debug API so a check on the
 * phone runs the same engine, cache and stores the user sees. Results are cached under filesDir
 * (not cacheDir, which the system may empty) so the last answers stay readable offline.
 */
class Services(ctx: Context, val http: Http) : SearchServices {
    /** The application context: the chat's token read and opening a result need one (#823 SearchAi). */
    val app: Context = ctx.applicationContext
    override val cfg: SearchConfig = Decl.config
    override val engine = SearchEngine(cfg, http, Cache(File(ctx.filesDir, "results")), System::currentTimeMillis)
    /** #1184 Cloud-CGC / Me-CGC: the fleet services behind them, addressed from the baked fleet declaration. */
    override val fleet: FleetCalls by lazy {
        FleetCalls(http, FleetEndpoint.parse(String(android.util.Base64.decode(BuildConfig.FLEET_ENDPOINTS_B64, android.util.Base64.DEFAULT), Charsets.UTF_8))) { FleetBearer.token(app) }
    }
    override val kg: KgHost by lazy { KgHost(this, KgAndroid(this)) }
    override val saved = SavedStore(SharedKv(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)))
    override val prefs = Prefs(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE), cfg)
    /** libs:ai's file store: the same chat-sessions.json and JSON shape the app always wrote. */
    val sessions = AiFileSessions(File(ctx.filesDir, "chat-sessions.json"))
    /** #823 the chat, hosted on libs:ai (SearchAi). */
    val ai: AiHost by lazy { SearchAi.host(this) }
    override val models = ModelCatalog(cfg, http, Cache(File(ctx.filesDir, "catalog")), System::currentTimeMillis)
    /** #913 the Agents tab (draft-only agents, runs, reports); null when the app declares no agents. */
    private var agentService: AgentService? = null
    override val agents: AgentService? get() = agentService ?: agentServiceFrom(this)?.also { agentService = it }

    /** Tests hand in an AgentService built on fakes. */
    fun installAgents(a: AgentService?) { agentService = a }

    override suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
    override fun now(): Long = System.currentTimeMillis()
    private val catalogueFetch = CatalogueFetch { url -> http.get(url, emptyMap(), cfg.timeoutMs).takeIf { it.code in 200..299 }?.body }
    override fun newAssistant(): Assistant = SearchAssistant(AiChatState(ai), catalogueFetch)

    override fun open(url: String) = Browser.open(app, url)
    override fun installed(pkg: String): Boolean? = app.packageManager.getLaunchIntentForPackage(pkg) != null
    override fun launch(pkg: String): Boolean = Launch.app(app, pkg)
    override fun keyStatus(provider: String): KeyStatus = Account.token(app, provider).let { KeyStatus(it.present, it.why) }
    override fun openKeySettings(provider: String): Boolean = Account.openSettings(app, provider)

    private fun id(name: String, type: String): Int = app.resources.getIdentifier(name, type, app.packageName)
    override fun text(name: String, vararg args: Any): String =
        id(name, "string").let { if (args.isEmpty()) app.getString(it) else app.getString(it, *args) }
    override fun color(name: String): Color? = id(name, "color").takeIf { it != 0 }?.let { Color(ContextCompat.getColor(app, it)) }
    @Composable override fun painter(name: String): Painter = painterResource(id(name, "drawable"))

    override fun day(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.UK).format(Date(ms))
    override fun stamp(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.UK).format(Date(ms))
    override fun grouped2(v: Double): String = String.format(Locale.ROOT, "%,.2f", v)

    @Composable override fun WebSearch(state: SearchState) = WebSearchPage(state)
    override fun newWebPane(): Any = WebSearchModel()

    companion object {
        const val PREFS = "cloud_search"

        @Volatile private var instance: Services? = null

        fun get(ctx: Context): Services = instance ?: synchronized(this) {
            instance ?: Services(ctx.applicationContext, UrlHttp(Decl.config.userAgent)).also { instance = it }
        }

        /** Tests hand in a fake network; the next [get] builds on it. */
        fun install(s: Services?) { instance = s }
    }
}
