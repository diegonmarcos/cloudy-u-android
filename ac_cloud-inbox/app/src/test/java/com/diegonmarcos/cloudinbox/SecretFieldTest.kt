package com.diegonmarcos.cloudinbox

import android.app.Application
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2498 what the keyboard is told about the field a recovery key is typed into. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SecretFieldTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the keyboard is asked not to learn or suggest`() {
        val asked = EditorInfo()
        compose.setContent {
            // The outer interceptor stands where the keyboard would: it is handed the request the field's own one made.
            InterceptPlatformTextInput({ request, _ ->
                request.createInputConnection(asked)
                awaitCancellation()
            }) { SecretField("", {}, "Key", "secret") }
        }
        compose.onNodeWithTag("secret").performClick()
        compose.waitForIdle()
        assertNotEquals(0, asked.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertNotEquals(0, asked.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
    }
}
