package com.diegonmarcos.cloudstore

import android.app.Application
import android.content.ComponentName
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.fragment.app.FragmentActivity
import com.diegonmarcos.superapp.appstore.StoreProgress
import com.diegonmarcos.superapp.appstore.StoreRow
import com.diegonmarcos.superapp.appstore.StoreRowLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** A downloading row keeps the whole app name and puts the progress on its own line below it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w420dp-h800dp")
class StoreDownloadingRowTest {
    private val compose = createAndroidComposeRule<FragmentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private fun layout(tag: String): TextLayoutResult {
        val out = ArrayList<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
        return out.single()
    }

    @Test fun `a long name stays whole and the progress sits on the line below`() {
        val name = "cloud-tools-small-llms"
        val progress = StoreRowLine.progress(44, 8_300_000, 18_800_000, 169_000, 100)
        val meta = "Update available · 06:44 02-01-27 · v0.1.31604395 · 18.8 MB · and more trailing words to force an ellipsis"
        compose.setContent {
            StoreRow.Item(name, false, {}, meta = meta, headTag = "head", metaTag = "meta", dotTag = "dot",
                progress = StoreProgress(44, progress, 0, "progress"), detail = {})
        }
        compose.onNodeWithTag("head").assertIsDisplayed()
        // the name is the head's second text, after the dot: read it by its own words
        val node = compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
        val out = ArrayList<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
        // measured by width, not hasVisualOverflow: the semantics layout rounds and can flag a text that fits
        val whole = out.single().multiParagraph.intrinsics.maxIntrinsicWidth
        assertFalse("the name is ellipsized", out.single().isLineEllipsized(0))
        assertTrue("the name is cut: drawn ${node.size.width}px of $whole", node.size.width >= whole - 1f)
        assertTrue("the meta is what gives way", layout("meta").isLineEllipsized(0))
        val head = compose.onNodeWithTag("head").fetchSemanticsNode().boundsInRoot
        val line = compose.onNodeWithTag("progress", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("progress below the head", line.top >= head.bottom)
        assertFalse(layout("progress").isLineEllipsized(0))
    }

    @Test fun `the progress line is short`() {
        assertEquals("44% · 8.3/18.8 MB · 169 kB/s · 2 min", StoreRowLine.progress(44, 8_300_000, 18_800_000, 169_000, 100))
        assertEquals("900 kB/18.8 MB", StoreRowLine.progress(-1, 900_000, 18_800_000, 0, -1))
    }
}
