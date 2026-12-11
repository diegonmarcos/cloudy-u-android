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

    @Test fun theSignInEngineIsBoundHere() {
        // #2091 phase 4: Cloud Me is the sign-in owner; build.json::engines.gh is baked into libs:account's BuildConfig (the lib-gh row's package)
        assertEquals("com.diegonmarcos.cloudlib.gh", BuildConfig.GH_ENGINE_PACKAGE)
        assertTrue(BuildConfig.GH_ENGINE_ACTION.endsWith(".ENGINE"))
        assertTrue(BuildConfig.GH_ENGINE_MIN_CONTRACT >= 1)
        assertTrue(BuildConfig.GH_ENGINE_POLL_MS > 0 && BuildConfig.GH_ENGINE_LOGIN_MAX_MS >= BuildConfig.GH_ENGINE_POLL_MS)
        assertEquals("github", BuildConfig.GH_ENGINE_RUNG)
        assertTrue("this app is the owner", com.diegonmarcos.superapp.profile.SignInOwner.isOwner(org.robolectric.RuntimeEnvironment.getApplication()))
    }
}
