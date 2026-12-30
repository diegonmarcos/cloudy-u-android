package com.diegonmarcos.cloudkgstore

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudkgstore.ui.KgAssistantPage
import com.diegonmarcos.cloudkgstore.ui.KgAssistantSessions
import com.diegonmarcos.cloudkgstore.ui.KgModelPickers
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [KgHost] on the phone, over the app's one [KgServices]. */
class KgHostAndroid(context: Context) : KgHost {
    private val app: Context = context.applicationContext
    private val svc = KgServices.get(app)

    override val nav: NavDecl by lazy { NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION) }
    override val kg: KgConfig get() = svc.kg
    override suspend fun refresh(): Boolean = withContext(Dispatchers.IO) { svc.refresh() }
    override suspend fun reload(): KgConfig = withContext(Dispatchers.IO) { svc.reload() }
    override val search: SearchConfig get() = svc.search
    override val engine: SearchEngine get() = svc.engine
    override val calls: KgCalls get() = svc.calls
    override val apps: List<KgApp> get() = svc.apps
    override val ports: Map<String, Int> get() = svc.ports
    override suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
    override fun open(url: String) = svc.open(url)

    override fun day(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
    override fun fixed2(v: Double): String = String.format(java.util.Locale.ROOT, "%.2f", v)

    override val gatewayUrl: String = BuildConfig.AI_GATEWAY_URL
    override val versionName: String = BuildConfig.VERSION_NAME
    override val gitSha: String = BuildConfig.GIT_SHORT_SHA

    // by name, so the shared screens read the same res/values the browser build copies
    @Suppress("DiscouragedApi")
    private fun id(name: String, type: String): Int = app.resources.getIdentifier(name, type, app.packageName)
        .also { require(it != 0) { "res: no $type $name" } }

    @Composable
    override fun string(name: String, args: Array<out Any>): String = if (args.isEmpty()) stringResource(id(name, "string")) else stringResource(id(name, "string"), *args)

    @Composable
    override fun color(name: String): Color = colorResource(id(name, "color"))

    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

    @Composable
    override fun Assistant(ready: Boolean, modifier: Modifier) = KgAssistantPage(remember(ready) { KgAi.chat(app) }, kg.ask.suggestions, modifier)

    @Composable
    override fun AssistantSessions(ready: Boolean, onPicked: () -> Unit) = KgAssistantSessions(remember(ready) { KgAi.chat(app) }, onPicked)

    @Composable
    override fun ModelPickers(ready: Boolean) = KgModelPickers(remember(ready) { KgAi.chat(app) })

    @Composable
    override fun MePage() = com.diegonmarcos.cloudkgstore.ui.MePage()

    override val hasPackageManager: Boolean = true
    override suspend fun phoneApps(): List<PhoneApp> = withContext(Dispatchers.IO) { PhoneApps.load(app.packageManager) }
    override suspend fun phoneDetail(pkg: String): PhoneDetail? = withContext(Dispatchers.IO) { PhoneApps.detail(app.packageManager, pkg) }
}
