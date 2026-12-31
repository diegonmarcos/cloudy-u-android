package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest

/** ISO 3166-1 alpha-2, as java.util.Locale.getISOCountries lists them (a browser names a region but lists none). */
private const val ISO_COUNTRIES =
    "AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR " +
    "CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU " +
    "ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ " +
    "MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI " +
    "SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW"

internal actual fun isoCountryCodes(): List<String> = ISO_COUNTRIES.split(' ')

@JsFun("(c) => new Intl.DisplayNames(['en'], { type: 'region' }).of(c)")
private external fun jsRegionName(code: String): String

internal actual fun englishCountryName(code: String): String = jsRegionName(code)

/** The browser's POST: the platform's fetch with the session cookie. A page served over https may not call a plain-http mesh address. */
internal actual suspend fun analyticsPost(url: String, headers: Map<String, String>, body: String): McpReply {
    require(!url.startsWith("http://")) { "a page served over https may not call a plain http mesh address" }
    val sent = headers - "User-Agent" - "Content-Type" - "Accept"
    val r = FleetPlatform.current.http.send(FleetRequest(url, method = "POST", body = body, contentType = headers["Content-Type"], accept = headers["Accept"], headers = sent))
    check(r.code != -1) { "unreachable: ${r.body.take(120)}" }
    return McpReply(r.code, r.body, r.headers["mcp-session-id"])
}
