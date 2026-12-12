package org.fossify.phone.sim

/** #2102 which of the three grants the live SIM page needs are held (phone state, phone numbers, fine location for cell info). */
data class SimPerms(val phoneState: Boolean, val phoneNumbers: Boolean, val location: Boolean) {
    val all: Boolean get() = phoneState && phoneNumbers && location
}

/**
 * #2102 one SIM's live radio, network and IMS state as Android exposes it. Null = not reported; [reasons] holds the exact reason a
 * reader could not get a value (keyed by [SimLiveRows] key), so every "n/a" states why. Pure data: no android types.
 */
data class SimLive(
    val rat: String? = null,
    val nrMode: String? = null,
    val band: String? = null,
    val channelLabel: String = "Channel",
    val channel: Int? = null,
    val pci: Int? = null,
    val cellId: String? = null,
    val areaLabel: String = "TAC / LAC",
    val area: Int? = null,
    val rsrp: Int? = null, val rsrq: Int? = null, val sinr: Int? = null, val rssi: Int? = null,
    val dbm: Int? = null, val asu: Int? = null, val level: Int? = null, val timingAdvance: Int? = null,
    val operatorName: String? = null, val operatorNumeric: String? = null,
    val simOperatorName: String? = null, val simOperatorNumeric: String? = null,
    val simCountry: String? = null, val networkCountry: String? = null,
    val roaming: Boolean? = null,
    val serviceState: Int? = null, val dataState: Int? = null, val dataActivity: Int? = null, val callState: Int? = null,
    val iface: String? = null,
    val apn: String? = null,
    val ipv4: List<String> = emptyList(), val ipv6: List<String> = emptyList(), val dns: List<String> = emptyList(),
    val mtu: Int? = null, val downKbps: Int? = null, val upKbps: Int? = null,
    val metered: Boolean? = null, val validated: Boolean? = null, val hasNetwork: Boolean = false,
    val imsNetwork: Boolean? = null,
    val volteSetting: Boolean? = null, val vowifiSetting: Boolean? = null,
    val volteCarrier: Boolean? = null, val wfcCarrier: Boolean? = null,
    val carrierConfig: List<SimRow> = emptyList(),
    val reasons: Map<String, String> = emptyMap(),
)

/** The rows of the Radio / Network and Data / IP cards, built from [SimLive]. Every value is real or "n/a (exact reason)". */
object SimLiveRows {
    const val UNAVAILABLE = Int.MAX_VALUE

    fun ok(v: Int?): Int? = v?.takeIf { it != UNAVAILABLE && it != Int.MIN_VALUE }

    private fun reason(l: SimLive, p: SimPerms, key: String, needsLocation: Boolean = false, default: String): String =
        l.reasons[key] ?: when {
            !p.phoneState -> "needs the Phone state permission"
            needsLocation && !p.location -> "needs the Location permission, Android hides cell info without it"
            else -> default
        }

    private fun <T> v(l: SimLive, p: SimPerms, key: String, value: T?, unit: String = "", needsLocation: Boolean = false, default: String = "the modem did not report it for this cell or network type"): String =
        value?.let { "$it$unit" } ?: "n/a (${reason(l, p, key, needsLocation, default)})"

    fun yn(b: Boolean?, l: SimLive, p: SimPerms, key: String, default: String): String =
        when (b) { true -> "Yes"; false -> "No"; null -> "n/a (${reason(l, p, key, false, default)})" }

    fun serviceState(s: Int?): String? = when (s) {
        0 -> "In service"; 1 -> "Out of service"; 2 -> "Emergency calls only"; 3 -> "Radio off"; null -> null; else -> "State $s"
    }
    fun dataState(s: Int?): String? = when (s) {
        0 -> "Disconnected"; 1 -> "Connecting"; 2 -> "Connected"; 3 -> "Suspended"; 4 -> "Disconnecting"; 5 -> "Handover"; null -> null; else -> "State $s"
    }
    fun dataActivity(a: Int?): String? = when (a) {
        0 -> "None"; 1 -> "Downlink"; 2 -> "Uplink"; 3 -> "Up and down"; 4 -> "Dormant"; null -> null; else -> "Activity $a"
    }
    fun callState(c: Int?): String? = when (c) { 0 -> "Idle"; 1 -> "Ringing"; 2 -> "Off hook"; null -> null; else -> "State $c" }

    fun kbps(k: Int?): String? = k?.takeIf { it > 0 }?.let { if (it >= 1000) "%.1f Mbit/s".format(java.util.Locale.ROOT, it / 1000.0) else "$it kbit/s" }

    /** Quality word for an RSRP (LTE / NR) in dBm. */
    fun quality(rsrp: Int?): String? = ok(rsrp)?.let { r -> when { r >= -80 -> "Excellent"; r >= -90 -> "Good"; r >= -100 -> "Fair"; r >= -110 -> "Poor"; else -> "Very poor" } }

    /** The signal bar fill, 0..1: the system level (0..4) when known, else from the dBm. */
    fun barFraction(level: Int?, dbm: Int?): Float =
        level?.let { (it.coerceIn(0, 4)) / 4f } ?: ok(dbm)?.let { ((it + 120) / 70f).coerceIn(0f, 1f) } ?: 0f

    fun radio(l: SimLive, p: SimPerms): List<SimRow> = listOf(
        SimRow("Service state", v(l, p, "service", serviceState(l.serviceState), default = "Android did not return a service state")),
        SimRow("RAT", v(l, p, "rat", l.rat)),
        SimRow("NR mode", l.nrMode ?: "n/a (${l.reasons["nr"] ?: "not a 5G connection, or Android cannot tell NSA from SA without the Android 12 display info"})"),
        SimRow("Operator", v(l, p, "operator", l.operatorName?.takeIf { it.isNotBlank() })),
        SimRow("Operator numeric", v(l, p, "operatorNumeric", l.operatorNumeric?.takeIf { it.isNotBlank() })),
        SimRow("SIM operator", v(l, p, "simOperator", l.simOperatorName?.takeIf { it.isNotBlank() })),
        SimRow("SIM operator numeric", v(l, p, "simOperatorNumeric", l.simOperatorNumeric?.takeIf { it.isNotBlank() })),
        SimRow("SIM country", v(l, p, "simCountry", l.simCountry?.takeIf { it.isNotBlank() }?.uppercase())),
        SimRow("Network country", v(l, p, "networkCountry", l.networkCountry?.takeIf { it.isNotBlank() }?.uppercase())),
        SimRow("Roaming", yn(l.roaming, l, p, "roaming", "Android did not report it")),
        SimRow("Band", v(l, p, "band", l.band, needsLocation = true, default = "this Android version or cell type does not expose the band")),
        SimRow(l.channelLabel, v(l, p, "channel", l.channel, needsLocation = true)),
        SimRow("PCI", v(l, p, "pci", l.pci, needsLocation = true, default = "only LTE, NR and UMTS cells carry one")),
        SimRow("Cell id", v(l, p, "cellId", l.cellId, needsLocation = true)),
        SimRow(l.areaLabel, v(l, p, "area", l.area, needsLocation = true)),
        SimRow("RSRP", v(l, p, "rsrp", ok(l.rsrp), " dBm", default = "only LTE and NR report RSRP")),
        SimRow("RSRQ", v(l, p, "rsrq", ok(l.rsrq), " dB", default = "only LTE and NR report RSRQ")),
        SimRow("SINR", v(l, p, "sinr", ok(l.sinr), " dB", default = "only LTE and NR report SINR")),
        SimRow("RSSI", v(l, p, "rssi", ok(l.rssi), " dBm", default = "Android 10 or later and an LTE cell report RSSI")),
        SimRow("Signal", v(l, p, "dbm", ok(l.dbm), " dBm")),
        SimRow("ASU", v(l, p, "asu", ok(l.asu))),
        SimRow("Signal level", v(l, p, "level", l.level?.let { "$it/4" })),
        SimRow("Timing advance", v(l, p, "ta", ok(l.timingAdvance), needsLocation = true, default = "only GSM and LTE cells report it")),
        SimRow("Data state", v(l, p, "dataState", dataState(l.dataState))),
        SimRow("Data activity", v(l, p, "dataActivity", dataActivity(l.dataActivity))),
        SimRow("Call state", v(l, p, "callState", callState(l.callState))),
        SimRow("IMS / voice", "", heading = true),
        SimRow("VoLTE (carrier config)", yn(l.volteCarrier, l, p, "volteCarrier", "the carrier config does not say")),
        SimRow("VoWiFi (carrier config)", yn(l.wfcCarrier, l, p, "wfcCarrier", "the carrier config does not say")),
        SimRow("VoLTE setting", yn(l.volteSetting, l, p, "volte", "the IMS setting needs carrier privileges or READ_PRIVILEGED_PHONE_STATE, which a third-party app cannot hold")),
        SimRow("VoWiFi setting", yn(l.vowifiSetting, l, p, "vowifi", "the IMS setting needs carrier privileges or READ_PRIVILEGED_PHONE_STATE, which a third-party app cannot hold")),
        SimRow("IMS network up", yn(l.imsNetwork, l, p, "ims", "Android lists no cellular IMS network")),
        SimRow("IMS registration", "n/a (${l.reasons["imsReg"] ?: "the IMS registration callback needs READ_PRECISE_PHONE_STATE or carrier privileges, which a third-party app cannot hold"})"),
        SimRow("Carrier config", "", heading = true),
    ) + (if (l.carrierConfig.isEmpty()) listOf(SimRow("Values", "n/a (${l.reasons["carrierConfig"] ?: "Android returned no carrier config for this SIM"})")) else l.carrierConfig)

    fun data(l: SimLive, p: SimPerms): List<SimRow> {
        val none = l.reasons["network"] ?: "no cellular data network is up for this SIM: mobile data is off, Wi-Fi carries the traffic, or another SIM is the data SIM"
        fun net(value: String?) = value ?: "n/a ($none)"
        fun list(x: List<String>) = x.takeIf { it.isNotEmpty() }?.joinToString(", ")
        return listOf(
            SimRow("APN", "n/a (${l.reasons["apn"] ?: "Android shows the APN name only to apps with carrier privileges; the interface name below identifies the bearer"})"),
            SimRow("Interface", net(l.iface)),
            SimRow("IPv4", net(list(l.ipv4))),
            SimRow("IPv6", net(list(l.ipv6))),
            SimRow("DNS", net(list(l.dns))),
            SimRow("MTU", net(l.mtu?.takeIf { it > 0 }?.toString())),
            SimRow("Downlink estimate", net(kbps(l.downKbps))),
            SimRow("Uplink estimate", net(kbps(l.upKbps))),
            SimRow("Metered", l.metered?.let { if (it) "Yes" else "No" } ?: "n/a ($none)"),
            SimRow("Validated", l.validated?.let { if (it) "Yes" else "No" } ?: "n/a ($none)"),
        )
    }
}
