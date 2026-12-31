package com.diegonmarcos.cloudsearch.kg

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsearch.SearchServices
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine

/**
 * What the API, Cloud, Me and Phone pages ask of the platform beyond what [SearchServices] already answers. The APK answers from
 * BuildConfig, PackageManager, the git clone and Cloud Store's dataset kg (KgAndroid); the browser from the declarations baked into
 * the page, fetch and local storage (KgWeb).
 */
interface KgPlatform {
    /** The page declaration (dataset kg); [KgConfig.EMPTY] until it is served. */
    val kg: KgConfig
    /** Reads the dataset when not yet held; true once served. */
    suspend fun refresh(): Boolean
    val calls: KgCalls
    val apps: List<KgApp>
    val ports: Map<String, Int>
    val gatewayUrl: String
    val versionName: String

    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)
    /** Me: the declared repository's page. */
    @Composable fun MePage()
    /** The knowledge-graph assistant and its model pickers (libs:ai), its system prompt and MCPs the dataset's. */
    @Composable fun Ask(ready: Boolean, modifier: Modifier)
    @Composable fun ModelPickers(ready: Boolean)

    /** The installed apps index is read from PackageManager: only a phone has one. */
    val hasPackageManager: Boolean
    suspend fun phoneApps(): List<PhoneApp>
    suspend fun phoneDetail(pkg: String): PhoneDetail?
}

/** What the ported pages read: the platform's own half, and Cloud Search's declaration, engine and browser door. */
class KgHost(private val services: SearchServices, private val platform: KgPlatform) {
    val kg: KgConfig get() = platform.kg
    suspend fun refresh(): Boolean = platform.refresh()
    val calls: KgCalls get() = platform.calls
    val apps: List<KgApp> get() = platform.apps
    val ports: Map<String, Int> get() = platform.ports
    val gatewayUrl: String get() = platform.gatewayUrl
    val versionName: String get() = platform.versionName
    val hasPackageManager: Boolean get() = platform.hasPackageManager
    suspend fun phoneApps(): List<PhoneApp> = platform.phoneApps()
    suspend fun phoneDetail(pkg: String): PhoneDetail? = platform.phoneDetail(pkg)

    val search: SearchConfig get() = services.cfg
    val engine: SearchEngine get() = services.engine
    suspend fun <T> io(block: () -> T): T = services.io(block)
    fun open(url: String) = services.open(url)
    fun day(ms: Long): String = services.day(ms)
    fun fixed2(v: Double): String = services.grouped2(v)

    @Composable fun Back(enabled: Boolean, onBack: () -> Unit) = platform.Back(enabled, onBack)
    @Composable fun MePage() = platform.MePage()
    @Composable fun Ask(ready: Boolean, modifier: Modifier) = platform.Ask(ready, modifier)
    @Composable fun ModelPickers(ready: Boolean) = platform.ModelPickers(ready)
}
