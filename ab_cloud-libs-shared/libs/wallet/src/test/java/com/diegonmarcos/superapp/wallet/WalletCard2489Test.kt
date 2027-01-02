package com.diegonmarcos.superapp.wallet

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2489 the business card and the QR gallery as shared screens: every field of the card, every declared code of the gallery, and each
 * code's payload exactly as the Android-only screens wrote it. SYNTHETIC data only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class WalletCard2489Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val colors = WalletColors(
        Color.Black, Color.DarkGray, Color.White, Color.Magenta, Color.Red, Color.Gray, Color.Black, Color.Blue, Color.Red,
    )
    private val manifest = """{"page":{"title":"Codes","subtitle":"Sub line"},
        "links":{"tree":{"type":"Linktree","value":"https://example.test/tree"}},
        "contact":{"given":"Ada","family":"Example","email":"ada@example.test","tel":"+000","birthday":"1970-01-01",
            "address":{"street":"1 Test St","city":"Testville","region":"TV","postalCode":"00000","country":"Nowhere"},
            "urls":[{"ref":"tree"},{"ref":"absent"},{"type":"Own","value":"https://example.test/own"}]},
        "qrcodes":[{"id":"a","title":"Tree code","category":"social","source":{"type":"url","ref":"tree"}},
            {"id":"b","title":"Plain code","source":{"type":"url","value":"https://example.test/"}},
            {"id":"c","title":"Card code","category":"vcard","source":{"type":"vcard"}}]}"""

    @Test
    fun `each code holds the payload the declaration names`() {
        val root = Json.parseToJsonElement(manifest).jsonObject
        val payloads = root.getValue("qrcodes").jsonArray.map { qrPayload(it.jsonObject, root) }
        assertEquals("https://example.test/tree", payloads[0])
        assertEquals("https://example.test/", payloads[1])
        assertEquals(
            listOf(
                "BEGIN:VCARD", "VERSION:3.0", "N:Example;Ada;", "FN:Ada Example", "EMAIL;TYPE=PERSONAL:ada@example.test",
                "TEL;TYPE=MOBILE:+000", "ADR;TYPE=HOME:;;1 Test St;Testville;TV;00000;Nowhere",
                "URL;TYPE=Linktree:https://example.test/tree", "URL;TYPE=Own:https://example.test/own", "BDAY:1970-01-01", "END:VCARD",
            ).joinToString("\r\n"),
            payloads[2],
        )
    }

    @Test
    fun `the business card draws every field of the profile`() {
        val profile = WalletProfile("Ada Example", "AE", "Example Co", "Testville", "example.test", "Engineer")
        compose.setContent { BusinessCard(WalletAndroidEnv(RuntimeEnvironment.getApplication()), profile, colors, onClose = {}) }
        for (text in listOf("Ada Example", "AE", "Example Co", "Testville", "example.test", "Engineer")) {
            compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun `the gallery draws the page heading, every declared code and Close`() {
        compose.setContent { QrGalleryContent(WalletAndroidEnv(RuntimeEnvironment.getApplication()), colors, Served(manifest), onClose = {}) }
        for (text in listOf("Codes", "Sub line", "Tree code", "Plain code", "Card code", "Close")) {
            compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun `the app's own newer copy of personal qrcodes is what the wallet draws`() {
        val env = WalletAndroidEnv(RuntimeEnvironment.getApplication()) { "own-copy" }
        compose.setContent {
            val served by env.qrManifest()
            androidx.compose.material3.Text(served?.text ?: "none")
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("own-copy").fetchSemanticsNodes().isNotEmpty() }
    }
}
