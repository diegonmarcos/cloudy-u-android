package com.diegonmarcos.cloudinbox

/** One entry of build.json::chat.networks: the one declared list of accounts the app can connect. */
data class Network(
    val id: String,
    val label: String,
    val badge: String,
    val color: Long,
    /** "server" (a Matrix or Mattermost sign-in), "qr", "phone", "token": how the bridge bot logs the network in. */
    val login: String,
    /** The bridge bot's localpart on the homeserver; empty for the two direct accounts. */
    val bot: String,
    /** The cloudy-u-containers folder that runs it. */
    val service: String,
    val deployed: Boolean,
) {
    val direct: Boolean get() = bot.isEmpty()

    /** The command the bridge bot takes to start a login (mautrix bridgev2). */
    val loginCommand: String get() = if (login == "qr" || login == "phone") "login $login" else "login"
}

enum class NetworkStatus(val label: String) { CONNECTED("connected"), AVAILABLE("tap to connect"), NOT_DEPLOYED("not deployed") }

/** [deployed]: the service folders cloudy-u-containers declares on a VM, read at build time (test/bridges.py). */
fun networks(declared: String, deployed: Set<String>): List<Network> = parseJson(declared).arr.map { n ->
    Network(
        n["id"].str, n["label"].str, n["badge"].str, n["color"].str.removePrefix("#").toLong(16) or 0xFF000000,
        n["login"].str, n["bot"].str, n["service"].str, n["service"].str in deployed,
    )
}

/** [linked] are the networks an account or a bridged room already exists for. */
fun status(n: Network, linked: Set<String>): NetworkStatus = when {
    n.id in linked -> NetworkStatus.CONNECTED
    n.direct || n.deployed -> NetworkStatus.AVAILABLE
    else -> NetworkStatus.NOT_DEPLOYED
}
