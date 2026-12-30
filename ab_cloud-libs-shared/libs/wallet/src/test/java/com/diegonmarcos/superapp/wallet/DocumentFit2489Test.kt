package com.diegonmarcos.superapp.wallet

import android.content.ComponentName
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import java.io.File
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

/**
 * #2489 every mock field, the long surname of the declared holder included, is drawn no wider than its box on the specimen: MEASURED with
 * the real text engine at the width the IDs list draws a card (360 dp screen less its 16 dp margins).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentFit2489Test {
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

    @Test
    fun `every document field fits its box`() {
        val json = File("../../../ac_cloud-wallet/app/src/main/assets/wallet.json").readText()
        val specimens = Specimens.parse(json)
        val documents = WalletStore.parseWalletJsonText(json).filter { it.category == "id" || it.category == "doc" }
        lateinit var measurer: TextMeasurer
        lateinit var density: Density
        compose.setContent {
            measurer = rememberTextMeasurer()
            density = LocalDensity.current
        }
        compose.waitForIdle()
        var fields = 0
        var surnames = 0
        for (card in documents) {
            val values = MockDocument.fields(card.kind, card.id, specimens.holder) + ("number" to card.number)
            for (back in listOf(false, true)) {
                val face = specimens.face(card.kind, back)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile("src/main/assets/${walletImagePath(face.image)}", bounds)
                // the face keeps its ratio inside the 328 x 200 dp slot of the list
                val width = with(density) { minOf(328f, 200f * bounds.outWidth / bounds.outHeight) * this.density }
                val height = width * bounds.outHeight / bounds.outWidth
                for (field in face.fields.filter { it.key != "photo" }) {
                    val text = values.getValue(field.key)
                    val box = width * field.w
                    val style = fieldStyle(field.key)
                    val size = fittedSize(measurer, text, style, box, height * field.h * 0.78f, density)
                    val drawn = measurer.measure(text, style.copy(fontSize = with(density) { size.toSp() }), softWrap = false, maxLines = 1)
                    assertTrue("${card.id} ${field.key}: ${drawn.size.width} px of text in a ${box} px box", drawn.size.width <= box + 1f)
                    assertTrue("${card.id} ${field.key}: unreadably small ($size px)", size >= 3f)
                    fields++
                    if (field.key == "surnames" || field.key == "holder" || field.key == "name") surnames++
                }
            }
        }
        assertTrue("no field measured", fields > 40)
        assertTrue("no name field measured", surnames > 0)
    }
}
