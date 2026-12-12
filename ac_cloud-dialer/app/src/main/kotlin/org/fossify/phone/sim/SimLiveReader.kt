package org.fossify.phone.sim

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TelephonyNetworkSpecifier
import android.os.Build
import android.os.PersistableBundle
import android.telephony.CarrierConfigManager
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthNr
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.Inet6Address

/**
 * #2102 live per-subscription radio and network state: TelephonyManager.createForSubscriptionId, CellInfo / CellSignalStrength,
 * ServiceState, ConnectivityManager / NetworkCapabilities / LinkProperties and the carrier config. [listen] registers a TelephonyCallback
 * (Android 12+; older versions are refreshed by the page's timer) that only says "something changed"; [snapshot] then reads everything.
 * Whatever Android or the grants hide is returned null with the exact reason in [SimLive.reasons]. Nothing here is logged.
 */
@SuppressLint("MissingPermission", "NewApi")
class SimLiveReader(private val ctx: Context) {
    private val tm: TelephonyManager? = ctx.getSystemService(TelephonyManager::class.java)
    private val cm: ConnectivityManager? = ctx.getSystemService(ConnectivityManager::class.java)

    /** The last TelephonyDisplayInfo override (NR NSA / advanced) a callback delivered, per subscription. */
    private val overrides = HashMap<Int, Int>()

    fun perms(): SimPerms = SimPerms(
        has(android.Manifest.permission.READ_PHONE_STATE),
        has(android.Manifest.permission.READ_PHONE_NUMBERS),
        has(android.Manifest.permission.ACCESS_FINE_LOCATION),
    )

    private fun has(p: String) = ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    // ── live updates ─────────────────────────────────────────────────────────────────────────────────────────────────
    /** Registers the telephony listeners for [subId]; [onChange] runs on the main thread. Returns the unregister action. */
    fun listen(subId: Int, onChange: () -> Unit): () -> Unit {
        val t = runCatching { tm?.createForSubscriptionId(subId) }.getOrNull() ?: return {}
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !has(android.Manifest.permission.READ_PHONE_STATE)) return {}
        val cb: TelephonyCallback = if (has(android.Manifest.permission.ACCESS_FINE_LOCATION)) CellCb(subId, onChange) else BaseCb(subId, onChange)
        val ok = runCatching { t.registerTelephonyCallback(ContextCompat.getMainExecutor(ctx), cb) }.isSuccess
        return { if (ok) runCatching { t.unregisterTelephonyCallback(cb) } }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private open inner class BaseCb(val subId: Int, val changed: () -> Unit) : TelephonyCallback(),
        TelephonyCallback.ServiceStateListener, TelephonyCallback.SignalStrengthsListener,
        TelephonyCallback.DataConnectionStateListener, TelephonyCallback.DataActivityListener,
        TelephonyCallback.DisplayInfoListener, TelephonyCallback.CallStateListener {
        override fun onServiceStateChanged(serviceState: ServiceState) = changed()
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = changed()
        override fun onDataConnectionStateChanged(state: Int, networkType: Int) = changed()
        override fun onDataActivity(direction: Int) = changed()
        override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
            overrides[subId] = telephonyDisplayInfo.overrideNetworkType
            changed()
        }
        override fun onCallStateChanged(state: Int) = changed()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private inner class CellCb(subId: Int, changed: () -> Unit) : BaseCb(subId, changed), TelephonyCallback.CellInfoListener {
        override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) = changed()
    }

    // ── snapshot ─────────────────────────────────────────────────────────────────────────────────────────────────────
    fun snapshot(subId: Int): SimLive {
        val p = perms()
        val why = HashMap<String, String>()
        val t = runCatching { tm?.createForSubscriptionId(subId) }.getOrNull()
            ?: return SimLive(reasons = mapOf("service" to "TelephonyManager is not available for this subscription"))
        fun <T> rd(key: String, f: () -> T?): T? = try { f() } catch (e: SecurityException) { why[key] = "Android refused the read (${e.javaClass.simpleName})"; null } catch (e: RuntimeException) { null }

        val serviceState = if (p.phoneState) rd("service") { t.serviceState?.state } else null
        val dataType = if (p.phoneState) rd("rat") { t.dataNetworkType } else null
        val override = overrides[subId]
        val rat = dataType?.takeIf { it != 0 }?.let { StatusFormat.rat(it) }
        var nrMode: String? = null
        if (dataType == 20) nrMode = "5G NR SA"
        else if (override == 3 || override == 4) nrMode = if (override == 4) "5G NR NSA (advanced / mmWave)" else "5G NR NSA"
        else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) why["nr"] = "NSA needs the Android 12 display info listener"

        // signal strength: no location needed
        var dbm: Int? = null; var asu: Int? = null; var rsrp: Int? = null; var rsrq: Int? = null; var sinr: Int? = null; var rssi: Int? = null
        var level: Int? = null; var ta: Int? = null
        if (p.phoneState && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ss = rd("dbm") { t.signalStrength }
            level = ss?.level
            ss?.cellSignalStrengths.orEmpty().forEach { c: CellSignalStrength ->
                if (dbm == null) { dbm = c.dbm; asu = c.asuLevel }
                if (c is CellSignalStrengthNr && rsrp == null) { rsrp = c.ssRsrp; rsrq = c.ssRsrq; sinr = c.ssSinr }
                else if (c is android.telephony.CellSignalStrengthLte && rsrp == null) {
                    rsrp = c.rsrp; rsrq = c.rsrq; sinr = c.rssnr; ta = c.timingAdvance
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) rssi = c.rssi
                }
            }
        }

        // cell identity: needs location
        var band: String? = null; var channel: Int? = null; var pci: Int? = null; var ci: String? = null; var area: Int? = null
        var channelLabel = "Channel"; var areaLabel = "TAC / LAC"
        if (p.phoneState && p.location) {
            val cell = rd("cellId") { t.allCellInfo }?.firstOrNull { it.isRegistered }
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cell is CellInfoNr -> {
                    val id = cell.cellIdentity as android.telephony.CellIdentityNr
                    channelLabel = "NR-ARFCN"; areaLabel = "TAC"
                    channel = SimLiveRows.ok(id.nrarfcn); pci = SimLiveRows.ok(id.pci); area = SimLiveRows.ok(id.tac)
                    ci = id.nci.takeIf { it != Long.MAX_VALUE }?.toString()
                    band = bands(id.bandsOrNull(), "n")
                }
                cell is CellInfoLte -> {
                    val id = cell.cellIdentity
                    channelLabel = "EARFCN"; areaLabel = "TAC"
                    channel = SimLiveRows.ok(id.earfcn); pci = SimLiveRows.ok(id.pci); area = SimLiveRows.ok(id.tac); ci = SimLiveRows.ok(id.ci)?.toString()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) band = bands(id.bands, "B")
                    cell.cellSignalStrength.let { s ->
                        ta = SimLiveRows.ok(s.timingAdvance) ?: ta
                        rsrp = SimLiveRows.ok(s.rsrp) ?: rsrp; rsrq = SimLiveRows.ok(s.rsrq) ?: rsrq; sinr = SimLiveRows.ok(s.rssnr) ?: sinr
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) rssi = SimLiveRows.ok(s.rssi) ?: rssi
                    }
                }
                cell is CellInfoWcdma -> {
                    val id = cell.cellIdentity
                    channelLabel = "UARFCN"; areaLabel = "LAC"
                    channel = SimLiveRows.ok(id.uarfcn); pci = SimLiveRows.ok(id.psc); area = SimLiveRows.ok(id.lac); ci = SimLiveRows.ok(id.cid)?.toString()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) band = bands(id.bands, "B")
                }
                cell is CellInfoGsm -> {
                    val id = cell.cellIdentity
                    channelLabel = "ARFCN"; areaLabel = "LAC"
                    channel = SimLiveRows.ok(id.arfcn); area = SimLiveRows.ok(id.lac); ci = SimLiveRows.ok(id.cid)?.toString()
                    ta = SimLiveRows.ok(cell.cellSignalStrength.timingAdvance) ?: ta
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) band = bands(id.bands, "B")
                }
                cell == null -> why["cellId"] = "Android lists no registered cell for this SIM"
            }
        }

        val net = cellularNetwork(subId)
        val cc = if (p.phoneState) rd("carrierConfig") { carrierConfig(subId) } else null
        var volte: Boolean? = null; var vowifi: Boolean? = null
        if (p.phoneState && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ims = runCatching { android.telephony.ims.ImsMmTelManager.createForSubscriptionId(subId) }.getOrNull()
            volte = try { ims?.isAdvancedCallingSettingEnabled } catch (e: SecurityException) { null } catch (e: RuntimeException) { null }
            vowifi = try { ims?.isVoWiFiSettingEnabled } catch (e: SecurityException) { null } catch (e: RuntimeException) { null }
        }
        val reg = if (p.phoneState) rd("roaming") { t.isNetworkRoaming } else null
        return SimLive(
            rat = rat, nrMode = nrMode, band = band, channelLabel = channelLabel, channel = channel, pci = pci, cellId = ci, areaLabel = areaLabel, area = area,
            rsrp = rsrp, rsrq = rsrq, sinr = sinr, rssi = rssi, dbm = dbm, asu = asu, level = level, timingAdvance = ta,
            operatorName = if (p.phoneState) rd("operator") { t.networkOperatorName } else null,
            operatorNumeric = if (p.phoneState) rd("operatorNumeric") { t.networkOperator } else null,
            simOperatorName = if (p.phoneState) rd("simOperator") { t.simOperatorName } else null,
            simOperatorNumeric = if (p.phoneState) rd("simOperatorNumeric") { t.simOperator } else null,
            simCountry = if (p.phoneState) rd("simCountry") { t.simCountryIso } else null,
            networkCountry = if (p.phoneState) rd("networkCountry") { t.networkCountryIso } else null,
            roaming = reg,
            serviceState = serviceState,
            dataState = if (p.phoneState) rd("dataState") { t.dataState } else null,
            dataActivity = if (p.phoneState) rd("dataActivity") { t.dataActivity } else null,
            callState = if (p.phoneState) rd("callState") { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) t.callStateForSubscription else @Suppress("DEPRECATION") t.callState } else null,
            iface = net?.iface, ipv4 = net?.ipv4.orEmpty(), ipv6 = net?.ipv6.orEmpty(), dns = net?.dns.orEmpty(), mtu = net?.mtu,
            downKbps = net?.down, upKbps = net?.up, metered = net?.metered, validated = net?.validated, hasNetwork = net != null,
            imsNetwork = imsNetwork(subId),
            volteSetting = volte, vowifiSetting = vowifi,
            volteCarrier = cc?.let { if (it.containsKey(CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL)) it.getBoolean(CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL) else null },
            wfcCarrier = cc?.let { if (it.containsKey(CarrierConfigManager.KEY_CARRIER_WFC_IMS_AVAILABLE_BOOL)) it.getBoolean(CarrierConfigManager.KEY_CARRIER_WFC_IMS_AVAILABLE_BOOL) else null },
            carrierConfig = cc?.let { carrierRows(it) }.orEmpty(),
            reasons = why,
        )
    }

    private fun android.telephony.CellIdentityNr.bandsOrNull(): IntArray? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) bands else null

    private fun bands(b: IntArray?, prefix: String): String? = b?.takeIf { it.isNotEmpty() }?.joinToString(" + ") { "$prefix$it" }

    private fun carrierConfig(subId: Int): PersistableBundle? =
        ctx.getSystemService(CarrierConfigManager::class.java)?.getConfigForSubId(subId)

    /** Readable carrier config values, only the keys the bundle actually holds. */
    private fun carrierRows(b: PersistableBundle): List<SimRow> = buildList {
        fun bool(label: String, key: String) { if (b.containsKey(key)) add(SimRow(label, if (b.getBoolean(key)) "Yes" else "No")) }
        fun str(label: String, key: String) { b.getString(key)?.takeIf { it.isNotBlank() }?.let { add(SimRow(label, it)) } }
        str("Carrier name", CarrierConfigManager.KEY_CARRIER_NAME_STRING)
        str("Config version", CarrierConfigManager.KEY_CARRIER_CONFIG_VERSION_STRING)
        bool("VoLTE available", CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL)
        bool("VoLTE provisioned", CarrierConfigManager.KEY_CARRIER_VOLTE_PROVISIONED_BOOL)
        bool("Wi-Fi calling available", CarrierConfigManager.KEY_CARRIER_WFC_IMS_AVAILABLE_BOOL)
        bool("Video calling available", CarrierConfigManager.KEY_CARRIER_VT_AVAILABLE_BOOL)
        bool("Show 4G for LTE", CarrierConfigManager.KEY_SHOW_4G_FOR_LTE_DATA_ICON_BOOL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.getLong(CarrierConfigManager.KEY_DATA_WARNING_THRESHOLD_BYTES_LONG, -2L).takeIf { it != -2L }?.let { add(SimRow("Data warning threshold", if (it < 0) "Off" else "${it / 1_000_000} MB")) }
            b.getLong(CarrierConfigManager.KEY_DATA_LIMIT_THRESHOLD_BYTES_LONG, -2L).takeIf { it != -2L }?.let { add(SimRow("Data limit threshold", if (it < 0) "Off" else "${it / 1_000_000} MB")) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.getIntArray(CarrierConfigManager.KEY_CARRIER_NR_AVAILABILITIES_INT_ARRAY)?.let {
            add(SimRow("NR modes", it.joinToString(" + ") { m -> when (m) { 1 -> "NSA"; 2 -> "SA"; else -> "mode $m" } }.ifBlank { "none" }))
        }
    }

    private class Net(val iface: String?, val ipv4: List<String>, val ipv6: List<String>, val dns: List<String>, val mtu: Int?, val down: Int?, val up: Int?, val metered: Boolean, val validated: Boolean)

    private fun cellularNetworks(subId: Int): List<Pair<Network, NetworkCapabilities>> {
        val c = cm ?: return emptyList()
        return runCatching {
            c.allNetworks.mapNotNull { n ->
                val caps = c.getNetworkCapabilities(n) ?: return@mapNotNull null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return@mapNotNull null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val sid = (caps.networkSpecifier as? TelephonyNetworkSpecifier)?.subscriptionId
                    if (sid != null && sid != subId) return@mapNotNull null
                }
                n to caps
            }
        }.getOrDefault(emptyList())
    }

    private fun imsNetwork(subId: Int): Boolean? =
        if (cm == null) null else cellularNetworks(subId).any { (_, caps) -> caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_IMS) }

    /** The internet-capable cellular network carrying [subId] (LinkProperties + NetworkCapabilities), null when none is up. */
    private fun cellularNetwork(subId: Int): Net? {
        val c = cm ?: return null
        val (n, caps) = cellularNetworks(subId).firstOrNull { (_, k) -> k.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } ?: return null
        val lp = runCatching { c.getLinkProperties(n) }.getOrNull() ?: return null
        val addrs = lp.linkAddresses.map { it.address }
        return Net(
            iface = lp.interfaceName,
            ipv4 = lp.linkAddresses.filter { it.address is Inet4Address }.mapNotNull { a -> a.address.hostAddress?.let { "$it/${a.prefixLength}" } },
            ipv6 = addrs.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress?.substringBefore('%') },
            dns = lp.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') },
            mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) lp.mtu else null,
            down = caps.linkDownstreamBandwidthKbps, up = caps.linkUpstreamBandwidthKbps,
            metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
    }
}
