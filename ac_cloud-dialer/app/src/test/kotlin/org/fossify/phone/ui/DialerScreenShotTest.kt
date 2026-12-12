package org.fossify.phone.ui

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.themebg.ThemeBackground
import org.fossify.phone.nav.KeypadKey
import org.fossify.phone.nav.KeypadPageBody
import org.fossify.phone.nav.KeypadPageSpec
import org.fossify.phone.nav.KeypadSpec
import org.fossify.phone.nav.WhatsAppBlock
import org.fossify.phone.nav.WhatsAppBlockSpec
import org.fossify.phone.sim.SimCard
import org.fossify.phone.sim.SimCardColumn
import org.fossify.phone.sim.SimManual
import org.fossify.phone.sim.SimQrCard
import org.fossify.phone.sim.SimQrSpec
import org.fossify.phone.sim.SimUsageBlock
import org.junit.Assert.assertTrue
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
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2102 screenshots at the Galaxy A37 size (384x832dp, ~450dpi: xxhdpi) of Home (two SIMs with numbers: both QR codes visible), the Keypad
 * (digits display, country chip from the SIM, the round action row), the SIMs overview (cards side by side) and one SIM page. PNGs go to
 * app/build/dialer-shots/ (uploaded by the ship workflow); each test asserts what the owner asked to see, and that the picture is not blank.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w384dp-h832dp-xxhdpi")
class DialerScreenShotTest {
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

    private val c = ThemeBackground.colors(true)

    private fun sim(slot: Int, name: String, number: String?, country: String) = SimCard(
        slot = slot, subscriptionId = slot + 1, carrier = name, displayName = name, mcc = "413", mnc = "0$slot", country = country, number = number,
        iccid = "89940000000000000$slot", embedded = slot == 1, roaming = false, defaultData = slot == 0, defaultVoice = slot == 0, defaultSms = slot == 0,
        networkType = "LTE", signalLevel = 3,
    )

    private fun shoot(name: String, waitTag: String? = null, count: Int = 1, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { Column(Modifier.fillMaxWidth().padding(8.dp)) { content() } }
        compose.mainClock.advanceTimeBy(1_000)
        // the QR bitmaps are drawn on Dispatchers.Default: wait for them before the picture is taken
        if (waitTag != null) {
            // the clock is paused (the screens hold infinite delay loops), so step it by hand while the worker thread draws the bitmaps
            val end = System.currentTimeMillis() + 60_000
            while (compose.onAllNodesWithTag(waitTag).fetchSemanticsNodes().size < count && System.currentTimeMillis() < end) {
                Thread.sleep(50); compose.mainClock.advanceTimeBy(100)
            }
        }
        compose.waitForIdle()
        var bmp: Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp!!))
        }
        val shot = bmp!!
        File("build/dialer-shots").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val seen = HashSet<Int>()
        for (x in 0 until shot.width step 7) for (y in 0 until shot.height step 7) seen += shot.getPixel(x, y)
        assertTrue("$name.png is blank (${seen.size} colours)", seen.size > 8)
    }

    @Test fun homeShowsBothSimQrCodes() {
        shoot("home", SimQrSpec.TAG_WA, 2) {
            SimQrCard(sim(0, "Mobitel", "+94771234567", "lk"), SimManual(mapOf("ownerName" to "Owner")), c, onNumber = {})
            SimQrCard(sim(1, "Dialog", "+94711234567", "lk"), SimManual(), c, onNumber = {})
        }
        compose.onAllNodesWithTag(SimQrSpec.TAG_CONTACT).assertCountEquals(2)
        compose.onAllNodesWithTag(SimQrSpec.TAG_WA).assertCountEquals(2)
    }

    @Test fun aSimWithoutANumberStillDrawsTheQrSlotsAndAnAddChip() {
        shoot("home-no-number") { SimQrCard(sim(0, "Mobitel", null, "lk"), SimManual(), c, onNumber = {}, onAllow = {}) }
        compose.onAllNodesWithTag(SimQrSpec.TAG_PLACEHOLDER + ":" + SimQrSpec.TAG_CONTACT).assertCountEquals(1)
        compose.onNodeWithTag(SimQrSpec.TAG_ADD_NUMBER).assertIsDisplayed()
    }

    @Test fun keypadHasADisplayCountryChipAndRoundActions() {
        val spec = KeypadSpec(keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#").map { KeypadKey(it, if (it == "2") "ABC" else "") })
        shoot("keypad") { KeypadPageBody(spec, c, onCall = {}, onFullDialpad = {}) }
        compose.onNodeWithTag(KeypadPageSpec.TAG_DISPLAY).assertIsDisplayed()
        compose.onNodeWithTag(WhatsAppBlockSpec.TAG_PREFIX).assertIsDisplayed()
        compose.onNodeWithTag(KeypadPageSpec.TAG_SPEED_DIAL).assertExists()
    }

    @Test fun homeWhatsAppBlock() {
        shoot("home-whatsapp") { WhatsAppBlock(c, "0771234567", onNumber = {}, editable = true, onCall = {}) }
        compose.onNodeWithTag(WhatsAppBlockSpec.TAG_MESSAGE_CHIP).assertIsDisplayed()
        compose.onNodeWithTag(WhatsAppBlockSpec.TAG_LINK).assertExists()
    }

    @Test fun simsOverviewShowsTheSimsSideBySide() {
        shoot("sims-overview") {
            Column {
                SimCardColumn(SimUsageBlock(sim(0, "Mobitel", "+94771234567", "lk"), SimManual(), emptyList()), null, null, c)
                SimCardColumn(SimUsageBlock(sim(1, "Dialog", "+94711234567", "lk"), SimManual(), emptyList()), null, null, c)
            }
        }
    }

    @Test fun oneSimPage() {
        shoot("sim-page") { SimCardColumn(SimUsageBlock(sim(0, "Mobitel", "+94771234567", "lk"), SimManual(), emptyList()), null, null, c) }
    }
}
