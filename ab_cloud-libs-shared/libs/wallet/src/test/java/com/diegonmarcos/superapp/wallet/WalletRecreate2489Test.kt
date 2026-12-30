package com.diegonmarcos.superapp.wallet

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.diegonmarcos.superapp.uikit.KitFragmentHost
import com.diegonmarcos.superapp.uikit.KitFragmentHostState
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

private const val CONTAINER = android.R.id.widget_frame

class RecreatePageFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        TextView(requireContext()).apply { text = "page" }
}

/** The shell of Cloud Wallet's MainActivity: a Compose screen whose page is a fragment. */
class RecreateHostActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(KitFragmentHostState.withoutFragments(savedInstanceState))
        setContent { KitFragmentHost(CONTAINER, Modifier.fillMaxSize()) { RecreatePageFragment() } }
    }
}

/**
 * #2489 the wallet's page survives a recreated activity (font size, theme, rotation): the fragment androidx restores has no container,
 * and the screen stayed black with no bar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletRecreate2489Test {

    private val compose = createAndroidComposeRule<RecreateHostActivity>()

    // A library has no manifest entry for the activity the compose rule launches.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, RecreateHostActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    @Test
    fun `the page is on screen before and after the activity is recreated`() {
        assertPageShown()
        compose.activityRule.scenario.recreate()
        assertPageShown()
    }

    private fun assertPageShown() {
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity { activity ->
            val pages = activity.supportFragmentManager.fragments
            assertEquals("one page fragment", 1, pages.size)
            assertTrue("the page's view is in no window", pages.single().view?.isAttachedToWindow == true)
        }
    }
}
