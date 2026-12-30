package com.diegonmarcos.cloudkgstore

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.superapp.bottomnav.NavDecl

/**
 * What the shared screens ask of the platform they run on. The APK answers with BuildConfig, resources, PackageManager, the git clone
 * and Cloud Store's dataset (KgHostAndroid); the browser with the same declarations baked into the page, fetch and local storage.
 */
interface KgHost {
    val nav: NavDecl
    /** The page declaration (dataset kg); [KgConfig.EMPTY] until it is served. */
    val kg: KgConfig
    /** Reads the dataset when not yet held; true once served. */
    suspend fun refresh(): Boolean
    /** Reads the dataset again and keeps the newer copy. */
    suspend fun reload(): KgConfig

    val search: SearchConfig
    val engine: SearchEngine
    val calls: KgCalls
    val apps: List<KgApp>
    val ports: Map<String, Int>
    /** Runs [block], whose network calls block, off the main thread (phone) or by replaying it as the answers arrive (browser). */
    suspend fun <T> io(block: () -> T): T
    fun open(url: String)

    /** The UTC day of an instant as yyyy-MM-dd, and a price with two decimals. */
    fun day(ms: Long): String
    fun fixed2(v: Double): String

    val gatewayUrl: String
    val versionName: String
    val gitSha: String

    @Composable fun string(name: String, args: Array<out Any>): String
    @Composable fun color(name: String): Color
    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)

    /** The assistant: libs:ai's page, its sessions list and its model pickers; rebuilt when [ready] turns true (the dataset arrived). */
    @Composable fun Assistant(ready: Boolean, modifier: Modifier)
    @Composable fun AssistantSessions(ready: Boolean, onPicked: () -> Unit)
    @Composable fun ModelPickers(ready: Boolean)

    /** Me: the declared repository's page. */
    @Composable fun MePage()

    /** The installed apps index is read from PackageManager: only a phone has one. */
    val hasPackageManager: Boolean
    suspend fun phoneApps(): List<PhoneApp>
    suspend fun phoneDetail(pkg: String): PhoneDetail?
}

val LocalKgHost = staticCompositionLocalOf<KgHost> { error("no KgHost") }

/** res/values/strings.xml by name, formatted when arguments are given. */
@Composable
fun str(name: String, vararg args: Any): String = LocalKgHost.current.string(name, args)

/** res/values/colors.xml by name. */
@Composable
fun color(name: String): Color = LocalKgHost.current.color(name)
