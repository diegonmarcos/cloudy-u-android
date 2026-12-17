package com.diegonmarcos.cloudaccount

import com.diegonmarcos.superapp.bottomnav.NavDecl
import org.json.JSONObject
import java.io.File

/**
 * #2091 step 4 Cloud Account's own build.json::ui is now the link to Cloud Me plus About. The suites below that drive libs:account's pages through
 * the real chrome of the former 43-page tree (SectionsTest, SectionScreensTest, HubTest, PersonalC3Test, AuthProvidersTest) read that tree from the
 * fixture Cloud Me's field-parity tester pins (ac_cloud-me/test/data/account-ui-before-step4-2091.json), so nothing they proved is dropped. Robolectric
 * suites only (org.json is real there).
 */
object LegacyAccountNav {
    private val ui: JSONObject by lazy { JSONObject(File("../../ac_cloud-me/test/data/account-ui-before-step4-2091.json").readText()).getJSONObject("ui") }

    /** The pre-reduction tree: bottom nav Vault | Config | Connect | Devices | Activity, default Vault, every section, page and strip. */
    val NAV: NavDecl by lazy { NavDecl.parse(ui.getJSONArray("sections"), ui.getJSONArray("bottom_nav").toString(), ui.getString("default_section")) }
}
