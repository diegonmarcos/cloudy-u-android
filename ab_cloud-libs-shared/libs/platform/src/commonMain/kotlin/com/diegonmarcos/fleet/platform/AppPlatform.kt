package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * #2216 S2/S4 what an app's ONE root composable (`AppRoot(platform, start)`, src/commonMain) receives from its host. Android: `AndroidAppPlatform(activity, docs)`
 * built by the Activity (libs/platform/src/main). Browser: `WasmAppPlatform(docs)` built by the generated web host (libs/platform/src/wasmJsMain). Parity runs:
 * [FixtureAppPlatform] on both sides, over the same recorded replies, so the two semantics dumps are of the same data.
 */
enum class PlatformTarget { ANDROID, BROWSER, FIXTURE }

interface AppPlatform {
    val target: PlatformTarget
    val http: FleetHttpEngine
    val files: FleetFiles
    val docs: AppDocs
    val actions: PlatformActions
    val media: MediaCapture
    val geo: Geo
    val biometric: Biometric
    val notifications: Notifications
    fun kv(name: String): KvStore
    fun secure(name: String): SecureStore

    /** #2279 the app's local database [name] (see [FleetDb]). */
    fun db(name: String): FleetDb

    /** The engine of a device-only feature, or null where the platform has none (the browser, a fixture). */
    fun <T : Any> device(feature: DeviceFeature, engine: () -> T): DeviceOnly<T> = DeviceOnly(feature, null)
}

/** The platform of the composition; the host provides it around AppRoot. */
val LocalAppPlatform = staticCompositionLocalOf<AppPlatform> { error("no AppPlatform: the host must provide LocalAppPlatform around AppRoot") }

/** The platform for code outside a composition (models, stores). The host installs it once, before AppRoot. */
object FleetPlatform {
    private var installed: AppPlatform? = null
    val current: AppPlatform get() = installed ?: error("FleetPlatform.install was not called by the host")
    fun install(p: AppPlatform) { installed = p }
    val isInstalled: Boolean get() = installed != null
}

/**
 * The parity platform: [replies] answers every request by URL (an unknown URL is code -1 "no fixture", never a network call), [docs] are the app's documents,
 * stores and files start from the given state, and every device feature is Unavailable. Same object on Robolectric and in the browser (guard G3).
 */
class FixtureAppPlatform(
    private val replies: Map<String, FleetReply> = emptyMap(),
    override val docs: AppDocs = MapDocs(emptyMap()),
    kvInitial: Map<String, Map<String, String>> = emptyMap(),
    filesInitial: Map<String, ByteArray> = emptyMap(),
) : AppPlatform {
    override val target = PlatformTarget.FIXTURE
    val requests = mutableListOf<FleetRequest>()
    override val http: FleetHttpEngine = object : FleetHttpEngine {
        override suspend fun send(request: FleetRequest): FleetReply {
            requests += request
            return replies[request.url] ?: FleetReply(-1, "no fixture for ${request.method} ${request.url}")
        }
    }
    override val files: FleetFiles = MemoryFiles(filesInitial)
    override val actions = RecordingActions()
    private val device = NoDevice("not in the parity fixture")
    override val media: MediaCapture = device
    override val geo: Geo = device
    override val biometric: Biometric = device
    override val notifications: Notifications = device
    private val stores = HashMap<String, MemoryKvStore>().also { m -> kvInitial.forEach { (k, v) -> m[k] = MemoryKvStore(v) } }
    override fun kv(name: String): KvStore = stores.getOrPut(name) { MemoryKvStore() }
    override fun secure(name: String): SecureStore = stores.getOrPut("secure:$name") { MemoryKvStore() }
    private val dbs = HashMap<String, MemoryFleetDb>()
    override fun db(name: String): FleetDb = dbs.getOrPut(name) { MemoryFleetDb() }
}
