package com.diegonmarcos.cloudwebserver

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.diegonmarcos.cloudwebserver.ui.SshdSection
import com.diegonmarcos.cloudwebserver.ui.SubPageBody
import com.diegonmarcos.cloudwebserver.ui.rememberActions
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import com.diegonmarcos.cloudwebserver.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2006 the Auth sub-pages are in the NATIVE tabs: the API sub-nav lists Auth, the SSHd tab has a sub-nav (Doors first, Auth) with the door
 * list still there, and the connected-users list is drawn from a payload (FAKE: no real secret anywhere in this file).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AuthNativeTest {
    @org.junit.Before fun installDevice() { com.diegonmarcos.cloudwebserver.device = com.diegonmarcos.cloudwebserver.AndroidDevice }   // #2490 the app does this

    @get:Rule val rule = createComposeRule()

    private fun buildJson(): JSONObject {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (d != null && !(File(d, "build.json").isFile && File(d, "build.json").readText().contains("\"name\": \"cloud-c3-webserver\""))) d = d.parentFile
        return JSONObject(File(d ?: error("build.json not found"), "build.json").readText())
    }

    private fun nav() = buildJson().getJSONObject("ui").let { NavDecl.parse(it.getJSONArray("sections"), it.getJSONArray("bottom_nav").toString(), "home") }

    @Test fun `the native API sub-nav lists an Auth tab`() {
        val pages = nav().section("api")!!.pages
        assertTrue(pages.any { it.id == "auth" && it.label == "Auth" })
        val sp = buildJson().getJSONArray("subpages")
        assertTrue((0 until sp.length()).map { sp.getJSONObject(it) }.any { it.getString("tab") == "api" && it.getString("id") == "auth" && it.getString("route").endsWith("/api-auth") })
    }

    @Test fun `the native SSHd tab has a sub-nav, Doors first and Auth`() {
        val pages = nav().section("sshd")!!.pages
        // N12: the id is unique in the app (API has its own auth). #2156 added the per-service Status and Exposure pages after them.
        assertEquals(listOf("doors", "sshd-auth", "sshd_status", "sshd_exposure"), pages.map { it.id })
        assertEquals("Auth", pages[1].label)
    }

    @Test fun `SSHd keeps the door list by default and draws Auth on its own page`() {
        rule.setContent { SshdSection(null) }
        rule.onNodeWithTag("c3_sshd").assertExists()
        rule.onNodeWithTag("c3_sshd_auth").assertDoesNotExist()
    }

    @Test fun `SSHd Auth is a page of its own, the door list is not drawn on it`() {
        rule.setContent { SshdSection("sshd-auth") }
        rule.onNodeWithTag("c3_sshd_auth").assertExists()
        rule.onNodeWithTag("c3_sshd").assertDoesNotExist()
    }

    @Test fun `connected users render from a fake auth payload and secrets stay masked`() {
        val p = JSONObject("""{"title":"SSHd Auth","note":"fake","groups":[
          {"title":"Auth layers","rows":[{"head":"Tokens","key":"sshd.token","badges":["on"],"lines":["fake layer"],"secrets":[{"setting":"value","label":"Token","set":true,"fp":"fp-0000"}]}]},
          {"title":"Connected users","rows":[{"head":"fake-user","badges":["key","sshd"],"lines":["from 192.0.2.7","since 12:00"]}]}]}""")
        rule.setContent { SubPageBody(p, rememberActions {}) }
        rule.onNodeWithText("fake-user", substring = true).assertIsDisplayed()
        rule.onNodeWithText("from 192.0.2.7", substring = true).assertIsDisplayed()
        rule.onNodeWithText("CONNECTED USERS", substring = true).assertIsDisplayed()
        rule.onNodeWithText("fp-0000", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Reveal").assertIsDisplayed()
    }
}
