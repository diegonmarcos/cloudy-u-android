package com.diegonmarcos.cloudsearch.kg

import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.data.FleetBearer
import com.diegonmarcos.cloudsearch.data.SearchAi
import com.diegonmarcos.cloudsearch.data.Services
import com.diegonmarcos.cloudsearch.ui.KgAskPage
import com.diegonmarcos.cloudsearch.ui.KgModelPickers
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** This build's declaration (four plain BuildConfig strings): always there, with or without Cloud Store (#1656). Null only when the build names no repository. */
val MeRepo.Companion.declared: MeRepo? get() = MeRepo(BuildConfig.ME_OWNER, BuildConfig.ME_REPO, BuildConfig.ME_REF.ifBlank { "main" }, BuildConfig.ME_ENTRY)
    .takeIf { it.owner.isNotBlank() && it.repo.isNotBlank() }

/** [KgPlatform] on the phone, over the app's one [Services]. */
class KgAndroid(private val svc: Services) : KgPlatform {
    private val app = svc.app

    /** #1547 the page declaration is the runtime dataset `kg` served by Cloud Store, never an APK asset; [KgConfig.EMPTY] until it is served. */
    private var served by mutableStateOf<KgConfig?>(null)
    override val kg: KgConfig get() = served ?: KgConfig.EMPTY
    override suspend fun refresh(): Boolean = withContext(Dispatchers.IO) { read() }
    private fun read(): Boolean {
        if (served == null) served = runCatching { FleetData.get(app, KgConfig.DATASET, own = true) { KgConfig.parse(it) } }.getOrNull()
        return served != null
    }

    private val services = KgService.parse(text(BuildConfig.FLEET_ENDPOINTS_B64))
    private var callsServed: KgCalls? = null
    override val calls: KgCalls get() = callsServed
        ?: KgCalls(svc.http, services, svc.cfg.cgc, kg.timeoutMs, kg.mcpPath) { FleetBearer.token(app) }.also { if (served != null) callsServed = it }
    override val apps: List<KgApp> = KgApp.parse(text(BuildConfig.FLEET_APPS_B64))
    override val ports: Map<String, Int> = KgApps.portsOfApps(text(BuildConfig.FLEET_APPS_B64))
    override val gatewayUrl: String = BuildConfig.AGENT_GATEWAY_URL
    override val versionName: String = BuildConfig.VERSION_NAME

    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

    @Composable
    override fun MePage() = com.diegonmarcos.cloudsearch.kg.MePage()

    // one chat per state of the dataset: one built before Cloud Store served it is rebuilt (the sessions are on disk)
    private val sessions = AiFileSessions(File(app.filesDir, "ai-sessions.json"))
    private var chat: AiChatState? = null
    private var builtFromServed = false
    private fun chat(ready: Boolean): AiChatState {
        chat?.let { if (builtFromServed || !ready) return it }
        builtFromServed = ready
        return AiChatState(SearchAi.host(svc, sessions, kg.ask.system)).also { it.chooseMcps(kg.ask.mcps.toSet()); chat = it }
    }

    @Composable
    override fun Ask(ready: Boolean, modifier: Modifier) = KgAskPage(remember(ready) { chat(ready) }, kg.ask.suggestions, modifier)

    @Composable
    override fun ModelPickers(ready: Boolean) = KgModelPickers(remember(ready) { chat(ready) })

    override val hasPackageManager: Boolean = true
    override suspend fun phoneApps(): List<PhoneApp> = withContext(Dispatchers.IO) { PhoneApps.load(app.packageManager) }
    override suspend fun phoneDetail(pkg: String): PhoneDetail? = withContext(Dispatchers.IO) { PhoneApps.detail(app.packageManager, pkg) }

    private fun text(b64: String) = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
}
