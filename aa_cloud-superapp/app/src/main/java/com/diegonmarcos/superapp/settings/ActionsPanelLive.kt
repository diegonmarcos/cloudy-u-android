package com.diegonmarcos.superapp.settings

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.configs.DeviceControls
import com.diegonmarcos.superapp.configs.QuickControls
import com.diegonmarcos.superapp.shellclient.ShellStatus
import com.diegonmarcos.superapp.ui.StatusLight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * #2169 The panel's live source: it reads the device through the very APIs the existing actions use (DeviceControls.byId reads and writes,
 * LauncherSettingsPrefs, GridColumns, Settings.System brightness, AudioManager for the volume) and answers PanelSource. A reading older than
 * [STALE_MS] is unknown (the page stops reading when it is not visible); a state that cannot be read is null, which the panel draws as "—".
 * Writes re-read the device and show what it says, never what was asked.
 */
internal class LivePanelSource(
    private val app: Context,
    private val scope: CoroutineScope,
    private val hooks: Hooks,
) : PanelSource {

    /** What only the page's fragment can do: the launcher-chrome flips, the system brightness grant, the Home picker, a message. */
    interface Hooks {
        fun flipToggle(item: LauncherSettingsPrefs.Item, on: Boolean)
        fun flipMaster(groupId: String, on: Boolean)
        fun applyBrightness(value: Int)
        fun applyScale()
        fun isDefaultLauncher(): Boolean
        fun openDefaultLauncher()
        fun say(message: String)
        /** #2177 open a launcher target ("page:actions/act-modes-all"), as a tile of the launcher would */
        fun openTarget(target: String)
        /** #2177 lock the screen (the header's power button); false when the app cannot */
        fun lockScreen(): Boolean
        /** the animated Background changed: repaint the launcher chrome and the home pane (what the Background section did after each write) */
        fun backgroundChanged() {}
        /** bumped by the page whenever a store it owns changed (a flip, a section): reading it subscribes the tile */
        fun epoch(): Int
    }

    private class Reading(val state: Boolean?, val readAt: Long, val blocked: String, val detail: String)

    private val readings = mutableStateMapOf<String, Reading>()
    private val writing = mutableStateMapOf<String, Boolean>()
    private val dynamic = mutableStateMapOf<String, Pair<DeviceControls.Row, DeviceControls.Control>>()
    private var tick by mutableIntStateOf(0)
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "actions-panel") }
    private val slowIo = Executors.newSingleThreadExecutor { r -> Thread(r, "actions-panel-slow") }
    private val ioDispatcher = io.asCoroutineDispatcher()
    private val slowDispatcher = slowIo.asCoroutineDispatcher()

    /** #2177 the media card's reading, written by the page from MediaHub.state (the real session list) */
    var mediaNow by mutableStateOf(PanelMedia.NONE)

    private val prefs by lazy { LauncherSettingsPrefs(app) }
    private val audio by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    fun close() { io.shutdownNow(); slowIo.shutdownNow() }

    private fun controlOf(id: String): DeviceControls.Control? = DeviceControls.byId[id] ?: dynamic[id]?.second

    /** The runtime tiles (one per installed fleet accessibility service), as items on the Security page. */
    fun extraItems(): List<PanelItem> = dynamic.values.map { (row, _) ->
        PanelItem(row.id, PanelKind.ROUND, PanelTopic.SECURITY, PanelOrigin.CONTROL, row.label, row.subtitle, row.icon, needsShell = true)
    }

    // ───────────────────────────── reads ─────────────────────────────

    /** Age the readings, then read the device again: one read per control id, each skipped while its previous read is out. */
    fun refresh(items: List<PanelItem>) {
        tick++
        for (g in DeviceControls.groups.filter { it.dynamic.isNotBlank() }) scope.launch(ioDispatcher) {
            val tiles = runCatching { DeviceControls.dynamicTiles(app, g) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) { for ((row, control) in tiles) { dynamic[row.id] = row to control; read(row.id, control) } }
        }
        for (item in items) if (item.origin == PanelOrigin.CONTROL) DeviceControls.byId[item.id]?.let { read(item.id, it) }
    }

    private fun read(id: String, control: DeviceControls.Control) {
        if (!inFlight.add(id)) return
        scope.launch(if (control.slow) slowDispatcher else ioDispatcher) {
            try {
                val probe = runCatching { control.sample(app) }.getOrNull()?.let { QuickControls.detailed(id, it) }
                val blocked = runCatching { control.blocked(app) }.getOrDefault("")
                val detail = runCatching { PanelReads.detailOf(app, id, probe?.state, probe?.detail.orEmpty()) }.getOrDefault(probe?.detail.orEmpty())
                withContext(Dispatchers.Main) { readings[id] = Reading(probe?.state, SystemClock.elapsedRealtime(), blocked, detail) }
            } finally { inFlight.remove(id) }
        }
    }

    private fun fresh(r: Reading?): Boolean? =
        if (r != null && r.readAt != 0L && SystemClock.elapsedRealtime() - r.readAt <= STALE_MS) r.state else null

    override fun state(item: PanelItem): PanelState {
        tick; hooks.epoch()
        return when (item.origin) {
            PanelOrigin.CONTROL -> {
                val r = readings[item.id]
                val control = controlOf(item.id)
                val on = fresh(r)
                // the light's own word (On, Off, Unknown, Not verifiable): a control that only knows a stored preference says so
                val word = control?.let { StatusLight.text(app, StatusLight.of(on, it.observed)) }
                PanelState(on, if (writing[item.id] == true) "…" else if (on == null && control?.observed != false) UNKNOWN else word,
                    r?.detail.orEmpty(), r?.blocked.orEmpty())
            }
            PanelOrigin.TOGGLE -> PanelState(toggleOn(item.arg))
            PanelOrigin.MASTER -> {
                val rows = LauncherSettingsPrefs.Config.toggles.filter { it.group == item.arg }
                val n = rows.count { prefs.toggle(it) }
                PanelState(rows.isNotEmpty() && n == rows.size, detail = "$n of ${rows.size} on")
            }
            PanelOrigin.BRIGHTNESS -> PanelState(level = runCatching { Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull())
            PanelOrigin.VOLUME -> PanelState(level = runCatching {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (max <= 0) null else audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
            }.getOrNull())
            PanelOrigin.MUTE -> PanelState(runCatching { audio.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrNull())
            PanelOrigin.SCALE -> PanelState(level = prefs.scale)
            PanelOrigin.SAVER_TIMEOUT -> PanelState(level = prefs.screensaverTimeout)
            PanelOrigin.STEPPER -> PanelState(level = if (item.id == ActionsPanel.ICONS_CLOUD) GridColumns.cloud(app) else GridColumns.phone(app))
            PanelOrigin.SAVER -> PanelState(prefs.screensaver == item.arg)
            PanelOrigin.PRESET -> PanelState(prefs.scale == item.arg.toIntOrNull())
            PanelOrigin.DEFAULT_LAUNCHER -> hooks.isDefaultLauncher().let {
                PanelState(it, detail = if (it) "✓ SuperApp is the active default launcher." else "SuperApp is NOT the default launcher yet.")
            }
            PanelOrigin.QUICK -> when (item.id) {
                ActionsPanel.QUICK_CAST -> PanelReads.cast(app).let { c -> PanelState(c?.first, c?.first?.let { if (it) "Casting" else "Off" }, c?.second.orEmpty()) }
                else -> PanelReads.screenLock(app).let { PanelState(it, it?.let { on -> if (on) "Secured" else "None" }, "KeyguardManager.isDeviceSecure=${it ?: UNKNOWN}") }
            }
            PanelOrigin.OPEN -> when (item.id) {
                ActionsPanel.OPEN_SMARTVIEW -> PanelReads.cast(app).let { c -> PanelState(c?.first, detail = if (c?.first == true) "Casting to ${c?.second.orEmpty()}" else "") }
                ActionsPanel.OPEN_MODES -> PanelState(PresetState.mode(app) != null, detail = PresetState.mode(app)?.let { "Mode: $it" } ?: "No mode on")
                else -> PanelState()
            }
            PanelOrigin.BACKGROUND -> backgroundState(item)
            PanelOrigin.SECTION, PanelOrigin.INFO -> PanelState()
        }
    }

    override fun media(): PanelMedia = mediaNow

    override fun media(cmd: PanelMediaCmd) {
        val action = when (cmd) {
            PanelMediaCmd.PREV -> com.diegonmarcos.superapp.media.MediaHub.Action.PREV
            PanelMediaCmd.PLAY_PAUSE -> com.diegonmarcos.superapp.media.MediaHub.Action.PLAY_PAUSE
            PanelMediaCmd.NEXT -> com.diegonmarcos.superapp.media.MediaHub.Action.NEXT
            PanelMediaCmd.OPEN -> com.diegonmarcos.superapp.media.MediaHub.Action.OPEN
        }
        scope.launch(ioDispatcher) { runCatching { com.diegonmarcos.superapp.media.MediaHub.send(app, action) } }
    }

    override fun header(button: PanelHeader) {
        when (button) {
            PanelHeader.EDIT -> hooks.openTarget("page:config/launcher-hub")
            PanelHeader.POWER -> if (!hooks.lockScreen()) hooks.say("Lock screen: grant the screen-lock admin on Configs > Perms first.")
            PanelHeader.SETTINGS -> openSystem("open:settings")
        }
    }

    /** #2177 follow-up: the animated Background's settings, read from the same prefs the section drew them from. */
    private fun backgroundState(item: PanelItem): PanelState {
        val shape = item.id.substringAfter(':').substringAfter(':')
        return when {
            item.id == ActionsPanel.BG_ENABLED -> PanelState(prefs.backgroundEnabled)
            item.id == ActionsPanel.BG_AUTO_ROTATE -> PanelState(prefs.backgroundAutoRotate)
            item.id == ActionsPanel.BG_CYCLE -> PanelState(prefs.backgroundCycleEnabled)
            item.id == ActionsPanel.BG_MINUTES -> PanelState(prefs.backgroundCycleEnabled, "${prefs.backgroundCycleMinutes} min",
                "Tap for the next cadence", level = prefs.backgroundCycleMinutes)
            item.id.startsWith("bg:shape:") -> PanelState(prefs.backgroundShape == shape)
            item.id.startsWith("bg:member:") -> PanelState(prefs.cycleShapeEnabled(shape))
            else -> PanelState()
        }
    }

    private fun tapBackground(item: PanelItem) {
        val shape = item.id.substringAfter(':').substringAfter(':')
        when {
            item.id == ActionsPanel.BG_ENABLED -> prefs.backgroundEnabled = !prefs.backgroundEnabled
            item.id == ActionsPanel.BG_AUTO_ROTATE -> prefs.backgroundAutoRotate = !prefs.backgroundAutoRotate
            item.id == ActionsPanel.BG_CYCLE -> prefs.backgroundCycleEnabled = !prefs.backgroundCycleEnabled
            item.id == ActionsPanel.BG_MINUTES -> prefs.backgroundCycleMinutes = PanelReads.nextMinutes(prefs.backgroundCycleMinutes, item.min, item.max)
            item.id.startsWith("bg:shape:") -> prefs.backgroundShape = shape
            item.id.startsWith("bg:member:") -> prefs.setCycleShapeEnabled(shape, !prefs.cycleShapeEnabled(shape))
        }
        hooks.backgroundChanged()
    }

    private fun toggleOn(id: String): Boolean? = runCatching {
        LauncherSettingsPrefs.Config.toggles.firstOrNull { it.id == id }?.let { prefs.toggle(it) }
    }.getOrNull()

    override fun info(item: PanelItem): List<String> {
        tick; hooks.epoch()
        return when (item.id) {
            ActionsPanel.INFO_SIM -> listOf(PanelReads.operator(app) ?: UNKNOWN, PanelReads.networkType(app) ?: UNKNOWN)
            ActionsPanel.INFO_POWER -> listOf(PanelReads.batteryLine(app) ?: UNKNOWN, PanelReads.powerSaver(app))
            ActionsPanel.INFO_CALLS -> PanelReads.sim(app, PanelReads.SimRole.CALLS)
            ActionsPanel.INFO_SMS -> PanelReads.sim(app, PanelReads.SimRole.SMS)
            ActionsPanel.INFO_DATA -> PanelReads.sim(app, PanelReads.SimRole.DATA)
            ActionsPanel.INFO_VPN -> listOf("VPN " + (PanelReads.vpnActive(app)?.let { if (it) "active" else "off" } ?: UNKNOWN),
                "Mesh " + (fresh(readings["mesh"])?.let { if (it) "up" else "down" } ?: UNKNOWN))
            else -> emptyList()
        }
    }

    // ───────────────────────────── writes ─────────────────────────────

    override fun tap(item: PanelItem) {
        when (item.origin) {
            PanelOrigin.CONTROL -> tapControl(item)
            PanelOrigin.TOGGLE -> LauncherSettingsPrefs.Config.toggles.firstOrNull { it.id == item.arg }
                ?.let { hooks.flipToggle(it, !prefs.toggle(it)) }
            PanelOrigin.MASTER -> hooks.flipMaster(item.arg, !(state(item).on ?: false))
            PanelOrigin.MUTE -> runCatching {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE, 0)
            }.onFailure { hooks.say("Mute: ${it.message ?: it.javaClass.simpleName}") }
            PanelOrigin.QUICK -> if (item.id == ActionsPanel.QUICK_CAST) openSystem("open:smartview") else openSystem("open:security")
            PanelOrigin.SAVER -> prefs.screensaver = item.arg
            PanelOrigin.BACKGROUND -> tapBackground(item)
            PanelOrigin.DEFAULT_LAUNCHER -> hooks.openDefaultLauncher()
            PanelOrigin.OPEN -> if (item.id == ActionsPanel.OPEN_MODES) hooks.openTarget("page:actions/act-modes-all") else openSystem(item.id)
            else -> Unit
        }
        tick++
    }

    private fun tapControl(item: PanelItem) {
        val control = controlOf(item.id) ?: return
        if (writing[item.id] == true) return
        val tapAction = control.tap
        when {
            control.set != null -> write(item, control, !(readings[item.id]?.state == true))
            tapAction != null -> {
                hooks.say(runCatching { tapAction(app) }.getOrElse { it.javaClass.simpleName })
                read(item.id, control)
            }
            else -> openOrSay(item, control)
        }
    }

    override fun longPress(item: PanelItem) {
        val control = if (item.origin == PanelOrigin.CONTROL) controlOf(item.id) else null
        if (control != null) openOrSay(item, control)
        else if (item.origin == PanelOrigin.QUICK || item.origin == PanelOrigin.OPEN) tap(item)
        else hooks.say("${item.label}: no settings screen behind it; tap switches it.")
    }

    private fun openOrSay(item: PanelItem, control: DeviceControls.Control) {
        val open = control.open
        if (open != null) open(app) else hooks.say(app.getString(R.string.control_no_menu, item.label))
    }

    /** Ask the device to change, then show what the device says: every write is followed by a fresh read. */
    private fun write(item: PanelItem, control: DeviceControls.Control, want: Boolean) {
        val set = control.set ?: return
        writing[item.id] = true
        scope.launch(if (control.slow) slowDispatcher else ioDispatcher) {
            val verdict = runCatching { set(app, want) }.getOrElse { DeviceControls.Verdict(false, it.message ?: it::class.java.simpleName) }
            val probe = runCatching { control.sample(app) }.getOrNull()?.let { QuickControls.detailed(item.id, it) }
            val blocked = runCatching { control.blocked(app) }.getOrDefault("")
            val detail = runCatching { PanelReads.detailOf(app, item.id, probe?.state, probe?.detail.orEmpty()) }.getOrDefault(probe?.detail.orEmpty())
            withContext(Dispatchers.Main) {
                writing.remove(item.id)
                readings[item.id] = Reading(probe?.state, SystemClock.elapsedRealtime(), blocked, detail)
                if (!verdict.ok) hooks.say(app.getString(R.string.control_write_refused, item.label, verdict.detail))
            }
        }
    }

    override fun setLevel(item: PanelItem, value: Int) {
        when (item.origin) {
            PanelOrigin.BRIGHTNESS -> { prefs.brightness = value; hooks.applyBrightness(value) }
            PanelOrigin.VOLUME -> runCatching {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max / 100).coerceIn(0, max), 0)
            }.onFailure { hooks.say("Volume: ${it.message ?: it.javaClass.simpleName}") }
            PanelOrigin.SCALE, PanelOrigin.PRESET -> { prefs.scale = value; hooks.applyScale() }
            PanelOrigin.SAVER_TIMEOUT -> prefs.screensaverTimeout = value
            PanelOrigin.STEPPER -> GridColumns.set(app, if (item.id == ActionsPanel.ICONS_CLOUD) GridColumns.Kind.CLOUD else GridColumns.Kind.PHONE, value)
            else -> Unit
        }
        tick++
    }

    private fun openSystem(id: String) {
        val action = when (id) {
            "open:display" -> Settings.ACTION_DISPLAY_SETTINGS
            "open:sound" -> Settings.ACTION_SOUND_SETTINGS
            "open:smartview" -> Settings.ACTION_CAST_SETTINGS
            "open:security" -> Settings.ACTION_SECURITY_SETTINGS
            "open:nearby" -> "com.google.android.gms.settings.ACTION_NEARBY"
            else -> Settings.ACTION_SETTINGS
        }
        // Device control has no settings screen: it is the Home app's controls (a launch intent), else the Android settings
        val tries = if (id == ActionsPanel.OPEN_DEVICES) listOf(
            app.packageManager.getLaunchIntentForPackage("com.google.android.apps.chromecast.app"), Intent(Settings.ACTION_SETTINGS))
        else listOf(Intent(action), Intent(Settings.ACTION_SETTINGS))
        val started = tries.filterNotNull().any { i -> runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        if (!started) hooks.say("Could not open the Android settings screen.")
    }

    companion object {
        const val REFRESH_MS = 10_000L
        const val STALE_MS = 25_000L
    }
}

/** The platform reads that name WHAT a control is connected to: the SSID, the Bluetooth device, the operator. Every one is null when unreadable. */
internal object PanelReads {

    /** The next cadence of the auto-cycle: the next step of 1, 5, 10, 15, 30, 60 inside [min]..[max], wrapping to [min]. */
    fun nextMinutes(current: Int, min: Int, max: Int): Int =
        listOf(1, 5, 10, 15, 30, 60).filter { it in min..max }.firstOrNull { it > current } ?: min

    /** The line under the status word of the pills (Wi-Fi + SSID, Bluetooth + device, data + operator); the probe's own detail otherwise. */
    fun detailOf(ctx: Context, id: String, on: Boolean?, probeDetail: String): String = when (id) {
        "wifi" -> if (on == true) (wifiSsid(ctx) ?: UNKNOWN) else ""
        "bluetooth" -> if (on == true) (bluetoothDevice(ctx) ?: UNKNOWN) else ""
        "mobile_data" -> if (on == true) listOfNotNull(operator(ctx), networkType(ctx)).joinToString(" ").ifBlank { UNKNOWN } else ""
        else -> probeDetail
    }

    fun wifiSsid(ctx: Context): String? = runCatching {
        // a screen-scoped read (the panel refreshes only while it is on screen), noted in the app's location ledger like the network table's
        com.diegonmarcos.superapp.perms.LocationUse.note(ctx, "settings.PanelReads.wifiSsid (Actions > All Wi-Fi pill)",
            "WifiManager.getConnectionInfo (SSID)", com.diegonmarcos.superapp.perms.LocationUse.Trigger.SCREEN)
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wm.connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" && it != "0x" }
    }.getOrNull()

    /** The connected Bluetooth audio device (AudioManager, no permission) or the first connected GATT device. */
    fun bluetoothDevice(ctx: Context): String? = runCatching {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val audio = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            ?.productName?.toString()?.takeIf { it.isNotBlank() }
        audio ?: (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)
            .getConnectedDevices(android.bluetooth.BluetoothProfile.GATT).firstOrNull()?.name?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** #2177 Cast: whether the screen goes to a remote display (MediaRouter's selected live-video route is not the phone's own) and its name. */
    fun cast(ctx: Context): Pair<Boolean, String>? = runCatching {
        val mr = ctx.getSystemService(Context.MEDIA_ROUTER_SERVICE) as android.media.MediaRouter
        val sel = mr.getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
        val casting = sel != null && sel != mr.defaultRoute
        casting to (if (casting) sel.name?.toString().orEmpty() else "")
    }.getOrNull()

    /** #2177 Screen lock: whether a PIN, pattern or password guards the device (KeyguardManager). */
    fun screenLock(ctx: Context): Boolean? = runCatching {
        (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure
    }.getOrNull()

    enum class SimRole { CALLS, SMS, DATA }

    /**
     * #2177 The SIM row: the default SIM for [role] (carrier and slot), "Ask always" when Android asks each time. Unreadable (no phone-state
     * grant, no telephony) is the dash, never a guess.
     */
    fun sim(ctx: Context, role: SimRole): List<String> = runCatching {
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return@runCatching listOf(UNKNOWN, "Phone-state grant missing")
        val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as android.telephony.SubscriptionManager
        val id = when (role) {
            SimRole.CALLS -> android.telephony.SubscriptionManager.getDefaultVoiceSubscriptionId()
            SimRole.SMS -> android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId()
            SimRole.DATA -> android.telephony.SubscriptionManager.getDefaultDataSubscriptionId()
        }
        val info = if (id == android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID) null else sm.getActiveSubscriptionInfo(id)
        when {
            info != null -> listOf(info.carrierName?.toString()?.takeIf { it.isNotBlank() } ?: UNKNOWN, "SIM ${info.simSlotIndex + 1}")
            role == SimRole.DATA -> listOf("None", operator(ctx) ?: UNKNOWN)
            else -> listOf("Ask always", operator(ctx) ?: UNKNOWN)
        }
    }.getOrDefault(listOf(UNKNOWN, UNKNOWN))

    fun operator(ctx: Context): String? = runCatching {
        (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).networkOperatorName?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** 5G / LTE / 3G / 2G from the telephony data type (needs the phone-state grant on Android 11+, then the active transport). */
    fun networkType(ctx: Context): String? = runCatching {
        val t = (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).dataNetworkType
        generation(t) ?: activeTransport(ctx)
    }.getOrElse { activeTransport(ctx) }

    fun generation(type: Int): String? = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
        else -> null
    }

    private fun caps(ctx: Context): NetworkCapabilities? = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)
    }.getOrNull()

    fun activeTransport(ctx: Context): String? = caps(ctx)?.let {
        when {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> null
        }
    }

    fun vpnActive(ctx: Context): Boolean? = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
    }.getOrNull()

    fun batteryLine(ctx: Context): String? = runCatching {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return@runCatching null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return@runCatching null
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        "${level * 100 / scale}%" + if (charging) " charging" else ""
    }.getOrNull()

    fun powerSaver(ctx: Context): String = runCatching {
        if ((ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode) "Power saver on" else "Power saver off"
    }.getOrDefault(UNKNOWN)
}

/** The host of a panel page inside [LauncherConfigFragment]: the live source, its ticker, the ADB card, the page's items. [topic] null = All. */
@Composable
internal fun ActionsPanelHost(frag: LauncherConfigFragment, topic: PanelTopic?) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val hooks = remember { frag.panelHooks() }
    val base = remember { ActionsPanel.items() }
    val source = remember { LivePanelSource(ctx, scope, hooks) }
    DisposableEffect(source) { onDispose { source.close() } }
    val all = base + source.extraItems()
    val items = if (topic == null) all else ActionsPanel.onPage(all, topic)
    // the page reads the device only while it is on screen: a page nobody looks at costs nothing
    val lifecycle = frag.viewLifecycleOwner.lifecycle
    LaunchedEffect(source) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { source.refresh(base); delay(LivePanelSource.REFRESH_MS) }
        }
    }
    // the ADB shell status card shows wherever a shell-dependent item is drawn (a real `id -u` round trip, read here and on Recheck)
    val needsCard = ActionsPanel.showsAdbCard(items)
    var shell by remember { mutableStateOf<ShellStatus?>(null) }
    var recheck by remember { mutableIntStateOf(0) }
    LaunchedEffect(needsCard, recheck) {
        if (needsCard) shell = withContext(Dispatchers.IO) { runCatching { com.diegonmarcos.superapp.shellclient.ShellClient.status(ctx) }.getOrNull() }
    }
    // #2177 the media card follows the real session list (MediaHub), the transport goes to the same session
    LaunchedEffect(source) {
        com.diegonmarcos.superapp.media.MediaHub.state.collect { st ->
            source.mediaNow = st.target?.let { PanelMedia(it.title, it.artist, it.playing) }
                ?: PanelMedia("", "", false, st.reason ?: "No media session is active")
        }
    }
    val adb: (@Composable () -> Unit)? = if (!needsCard) null else ({
        AdbStatusLine(shell, Modifier.testTag(LauncherPresetsFragment.TAG_ADB), recheck = { recheck++ }) {
            com.diegonmarcos.superapp.system.AdbReadiness.openAdbShell(frag.requireContext())
        }
    })
    // Actions > All is the One UI quick panel (#2177); each topic page keeps the topic panel
    if (topic == null) OneUiPanelContent(items, source, Modifier.padding(bottom = 16.dp), adbCard = adb, section = { frag.PanelSectionBody(it) })
    else ActionsPanelContent(
        items, source, ActionsPanel.columnsFor(LocalConfiguration.current.screenWidthDp), Modifier.padding(bottom = 16.dp),
        adbCard = adb,
        section = { frag.PanelSectionBody(it) },
    )
}
