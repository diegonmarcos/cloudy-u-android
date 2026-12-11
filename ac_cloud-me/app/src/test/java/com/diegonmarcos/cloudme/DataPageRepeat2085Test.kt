package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2085 DataPage2058Test's wait timed out once in a few CI runs, a different page each time (Text Browser, Bin Installers): every Data page is
 * drawn [ROUNDS] times here so the condition behind it shows up in one run, not one run in four. The wait is the same (no source left on
 * "Reading…" within 20 s) and a timeout reports its reason (DataPageWait). Red before the fix: 2 of 64 draws on x86_64 in run 48728690046, every
 * source read (its DATA_SOURCE line logged), no snapshot change pending, the IO workers idle: the page's last write of its results, made on the
 * IO worker the test dispatcher resumed the effect on, never reached the LazyColumn measured on the main thread. DataPageScreen now writes them
 * on the main thread.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataPageRepeat2085Test(private val page: String, @Suppress("unused") private val round: Int) {
    companion object {
        const val ROUNDS = 24
        private val PAGES = listOf("text/data-browser", "text/data-nav", "text/data-tasks", "text/data-mail", "text/data-notes", "media/data-gallery", "bin/data-drive", "bin/data-installers")
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} #{1}")
        fun params(): List<Array<Any>> = (1..ROUNDS).flatMap { r -> PAGES.map { arrayOf<Any>(it, r) } }
    }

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

    @Test fun `every source of the page ends in a reason or an answer`() {
        val block = JSONArray(BuroLlcTestData.text("data/ui/$page.json")).getJSONObject(0)
        compose.setContent { DataPageScreen(block, Modifier.fillMaxSize()) }
        DataPageWait.untilRead(compose, page)
    }
}
