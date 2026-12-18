package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudlib.projhome.LocalBannerFetch
import com.diegonmarcos.cloudlib.projhome.LocalBannerLoadContext
import com.diegonmarcos.cloudlib.projhome.ProjBanners
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.junit.Assert.assertEquals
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
 * #2182 parity: Lnktree > Projects > Home, now libs:proj-home's page, draws exactly what the former in-app page drew, derived from the declaration with the former rules
 * (groups = the Lnktree pages with leaves or a banner; per group a header and its banner; per leaf a tile and its icon; a group without leaves is one tile) and nothing else;
 * a tap opens page:lnktree/<id>.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h8000dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjHomeParity2182Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                shadowOf(RuntimeEnvironment.getApplication().packageManager).addActivityIfNotPresent(ComponentName(RuntimeEnvironment.getApplication(), ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private fun tags(prefix: String): List<String> = compose.onAllNodes(SemanticsMatcher("tag $prefix") { n ->
        n.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
    }, useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }

    @Test fun `the shared page draws the former page's headers, banners, tiles and icons, and a tap opens page lnktree id`() {
        var opened = ""
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides { _: String -> null },
                LocalMeTarget provides { opened = it },
            ) { CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) { ProjHomeScreen() } }
        }
        compose.waitForIdle()
        val banners = ProjBanners.entries(RuntimeEnvironment.getApplication())
        val groups = Sections.byId(ProjTileIcons.SECTION)!!.pages.filter { it.pages.isNotEmpty() || it.id in banners }
        assertTrue(groups.size >= 8)
        val leaves = groups.flatMap { it.pages }
        val bare = groups.filter { it.pages.isEmpty() }
        assertEquals(groups.map { "me:projhome:group:${it.id}" }, tags("me:projhome:group:"))
        assertEquals(groups.filter { it.id in banners }.map { "me:projhome:banner:${it.id}" }, tags("me:projhome:banner:"))
        assertEquals(bare.map { "me:projhome:tile:${it.id}" }.toSet() + leaves.map { "me:projhome:tile:${it.id}" }, tags("me:projhome:tile:").toSet())
        assertEquals(leaves.map { "me:projhome:icon:${it.id}" }.toSet() , tags("me:projhome:icon:").toSet())
        compose.onNodeWithTag("me:projhome:grid").assertExists()
        val first = leaves.first()
        compose.onNodeWithTag("me:projhome:tile:${first.id}", useUnmergedTree = true).performClick()
        assertEquals("page:lnktree/${first.id}", opened)
    }
}
