package app.sterna.ui.settings

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** #2406 the Accounts row: every account is a chip, RSS among them, then Manage and the four kinds of Add. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h640dp-mdpi", application = android.app.Application::class)
class MailConfigsAccountsRowTest {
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

    @Test fun `RSS is listed as an account and picking one reports it`() {
        val picked = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val chips = listOf(AccountChip("a1", "me@dnm", 12, AccountDot.OK), AccountChip(RSS_ACCOUNT_ID, "RSS", null, AccountDot.UNKNOWN))
        compose.setContent { AccountsRow(chips, "a1", { picked.add(it) }, { opened.add(it) }) }
        compose.onNodeWithText("12", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(ConfigTags.account(RSS_ACCOUNT_ID)).performClick()
        compose.onNodeWithTag(ConfigTags.MANAGE).performScrollTo().performClick()
        for (label in listOf("JMAP", "IMAP/SMTP", "RSS", "Alias")) {
            compose.onNodeWithTag(ConfigTags.ADD).performScrollTo().performClick()
            compose.onAllNodesWithTextLast(label).performClick()
        }
        assertEquals(listOf(RSS_ACCOUNT_ID), picked)
        assertEquals(listOf("accounts", "addAccount", "addAccount", "alertAccounts", "identities"), opened)
    }

    /** The menu entry: the last node of that text (the RSS chip holds the same word as the RSS entry). */
    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextLast(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).let { it[it.fetchSemanticsNodes().size - 1] }
}
