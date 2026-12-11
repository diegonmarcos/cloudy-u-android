package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.account.BuildConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application
import java.util.Base64

/** #2091 P3 step 1: libs:account is compiled into Cloud Me and baked ITS declaration (build.json::ui.account of this app), as Cloud Account's does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccountHosted2091Test {
    private fun decl() = JSONObject(String(Base64.getMimeDecoder().decode(BuildConfig.UI_ACCOUNT_B64)))

    @Test fun theBakedDeclarationIsThisAppsOwn() {
        val d = decl()
        assertTrue("forges", d.getJSONArray("forges").length() >= 1)
        assertEquals("the eight setup steps", 8, d.getJSONObject("runbook").getJSONArray("steps").length())
        assertTrue("perms verbs", d.getJSONObject("perms").getJSONObject("shell_verbs").length() >= 6)
    }

    @Test fun noSignInEngineIsBoundHere() {
        // Cloud Account stays the sign-in owner: a host without engines.gh bakes an empty binding.
        assertEquals("", BuildConfig.GH_ENGINE_PACKAGE)
    }
}
