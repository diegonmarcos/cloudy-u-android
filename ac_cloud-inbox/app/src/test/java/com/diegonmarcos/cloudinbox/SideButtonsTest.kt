package com.diegonmarcos.cloudinbox

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2498 both side buttons open their card with the declared entries, with no account connected. */
@RunWith(RobolectricTestRunner::class)
// A phone-sized window: the default 320x470dp one is smaller than any phone the app runs on.
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class SideButtonsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun `filters card`() {
        compose.onNodeWithTag("side_filters").performClick()
        listOf("groups", "dm", "unanswered", "drafts", "unread", "all").forEach { compose.onNodeWithTag("filter_$it").assertIsDisplayed() }
        assertEquals(listOf("Groups", "DMs", "Unanswered", "Drafts", "Unread", "All"), Filter.entries.map { it.label })
    }

    @Test fun `actions card`() {
        compose.onNodeWithTag("side_actions").performClick()
        listOf("search", "goto_inbox", "goto_archive", "settings").forEach { compose.onNodeWithTag("action_$it").assertIsDisplayed() }
        val spaces = listOf(Workspace("matrix", "!s", "Family", "matrix", 1))
        assertEquals(listOf("Search", "Go to Inbox", "Go to Archive", "Go to Family", "Settings"), actions(spaces).map { it.label })
    }
}
