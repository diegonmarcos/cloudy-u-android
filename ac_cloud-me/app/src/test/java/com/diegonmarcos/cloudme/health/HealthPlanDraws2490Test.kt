package com.diegonmarcos.cloudme.health

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import org.robolectric.annotation.GraphicsMode

/** #2490 every declared field of the plan files is on screen in the plan pages the phone and the browser both draw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthPlanDraws2490Test {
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

    @Test fun `every declared field of the plan and the programme is drawn`() {
        val c = HealthTestData.content()
        val env = HealthEnv(c, HealthUserData(), update = {}, go = {}, pageLabel = { "label of $it" })
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HomePage(env)
                TimelinePage(env)
                ObjectivesPage(env)
                CulinaryPage(env)
                BiomarkersPage(env)
                ShopPage(env)
                WorkoutBoard(env)
            }
        }
        compose.waitForIdle()
        val declared = listOf(c.home.title, c.home.subtitle) +
            c.home.clusters.flatMap { cl -> listOf(cl.label) + cl.pages.map { "label of $it" } } +
            c.plan.timeline.flatMap { e -> listOf(e.time, e.title, e.body) + (e.items + e.supplements).map { it.name } } +
            c.plan.objectives.flatMap { listOf(it.title, it.body) } +
            c.plan.culinary.flatMap { listOf(it.method, it.nutrient, it.effect, it.how) } +
            c.plan.biomarkers.flatMap { listOf(it.label, it.note, HealthFormulas.rangeText(it)) } +
            HealthFormulas.shopping(c.plan).flatMap { listOf(it.item.name, it.item.category, it.item.pack.label) } +
            c.workout.flatMap { d -> listOf(d.label) + d.exercises.flatMap { listOf(it.name, it.scheme, it.note) } }
        val missing = declared.filter { it.isNotBlank() }.distinct().filter { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isEmpty() }
        assertEquals("fields the files declare and the pages do not show", emptyList<String>(), missing)
    }
}
