package com.diegonmarcos.superapp.configs

import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.wifi.WifiShare

/** #2074 pure: where the Link share block's password comes from, the `wifi.psk.<ssid>` App credential filed in Cloud Account. */
object WifiPskSource {
    /** The credential id the owner files a network's passphrase under: `wifi.psk.` + the SSID (slug: other characters become `_`). */
    fun id(ssid: String) = "wifi.psk." + AppCredentialsContract.slug(ssid)

    /** A read credential as the share block shows it: the value and its source, or the reason and where to file it. */
    fun of(ssid: String, c: AppCredentialsContract.Credential): WifiShare.Psk =
        if (c.present) WifiShare.Psk(c.value, "Cloud Account > App credentials > ${id(ssid)} (filed by the owner)", "", "")
        else WifiShare.Psk.none(c.line, "Cloud Account > App credentials > ${id(ssid)}")
}
