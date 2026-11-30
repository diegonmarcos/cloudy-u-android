// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.settings

import android.text.InputType
import android.view.inputmethod.EditorInfo
import helium314.keyboard.latin.autofill.FieldMode
import helium314.keyboard.latin.autofill.FieldPolicy
import helium314.keyboard.settings.keyboardConfigsRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1990 Make Suggestions Always on: ON by default; with it on a password / no-personalised-learning / web field yields
 * suggestions AND learning, with it off the prior per-field suppression is back. Pure JVM; mutations in
 * .github/workflows/keyboard-suggestions-mutation.yml.
 */
class AlwaysOnSuggestionsTest {
    private val text = InputType.TYPE_CLASS_TEXT
    private val password = text or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val web = text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT

    private fun src(p: String) = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, p) }.first { it.isFile }.readText()

    @Test fun defaultsAreOnForEveryField() {
        assertTrue(AlwaysOnSuggestions.DEFAULT)
        assertEquals("suggestions_always_on", AlwaysOnSuggestions.PREF)
        assertTrue(Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS)
        assertFalse("web edit fields are not excepted", Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT)
    }

    @Test fun onShowsSuggestionsInPasswordAndWebFields() {
        // a password field: the field itself says mayOverride = false, the toggle still wins
        assertTrue(AlwaysOnSuggestions.overrideShowingSuggestions(true, false, false, true, password))
        assertTrue(AlwaysOnSuggestions.overrideShowingSuggestions(true, false, true, false, password))
        assertTrue(AlwaysOnSuggestions.overrideShowingSuggestions(true, true, false, true, web))
    }

    @Test fun offKeepsThePriorRule() {
        assertFalse("a password field is never overridden", AlwaysOnSuggestions.overrideShowingSuggestions(false, false, true, false, password))
        assertFalse("the always-show preference off", AlwaysOnSuggestions.overrideShowingSuggestions(false, true, false, false, text))
        assertTrue(AlwaysOnSuggestions.overrideShowingSuggestions(false, true, true, false, text))
        assertFalse("web edit excepted", AlwaysOnSuggestions.overrideShowingSuggestions(false, true, true, true, web))
        assertTrue("web edit not excepted", AlwaysOnSuggestions.overrideShowingSuggestions(false, true, true, false, web))
    }

    @Test fun onLearnsInPasswordNoLearningAndSuppressedFields() {
        assertFalse(AlwaysOnSuggestions.incognito(true, false, noLearning = true, passwordField = false, autofillSuppressed = false))
        assertFalse(AlwaysOnSuggestions.incognito(true, false, noLearning = false, passwordField = true, autofillSuppressed = false))
        assertFalse(AlwaysOnSuggestions.incognito(true, false, noLearning = true, passwordField = true, autofillSuppressed = true))
    }

    @Test fun incognitoByTheUsersOwnChoiceStillStopsLearning() {
        assertTrue(AlwaysOnSuggestions.incognito(true, true, false, false, false))
        assertTrue(AlwaysOnSuggestions.incognito(false, true, false, false, false))
    }

    @Test fun offTheFieldFlagsForceIncognitoAgain() {
        assertTrue(AlwaysOnSuggestions.incognito(false, false, noLearning = true, passwordField = false, autofillSuppressed = false))
        assertTrue(AlwaysOnSuggestions.incognito(false, false, noLearning = false, passwordField = true, autofillSuppressed = false))
        assertTrue(AlwaysOnSuggestions.incognito(false, false, noLearning = false, passwordField = false, autofillSuppressed = true))
        assertFalse(AlwaysOnSuggestions.incognito(false, false, false, false, false))
    }

    @Test fun fieldPolicyKeepsTheRowOnWhenAlwaysOnAndSuppressesWhenOff() {
        val noLearning = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        listOf(password to 0, text to noLearning, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD to 0).forEach { (type, ime) ->
            val off = FieldPolicy.decide(type, ime)
            assertTrue("off: 0x${type.toString(16)} suppressed", off.suppressed)
            val on = FieldPolicy.decide(type, ime, alwaysOn = true)
            assertEquals("on: 0x${type.toString(16)}", FieldMode.NORMAL, on.mode)
            assertNull("no profile value is offered into a secret field", on.key)
            assertFalse(on.snippets)
            assertTrue(on.reason.startsWith("always_on:"))
        }
        assertTrue(FieldPolicy.decide(text, 0, listOf("one-time-code"), alwaysOn = false).suppressed)
        assertFalse(FieldPolicy.decide(text, 0, listOf("one-time-code"), alwaysOn = true).suppressed)
        // an ordinary field is untouched by the toggle
        assertEquals(FieldPolicy.decide(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0), FieldPolicy.decide(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, alwaysOn = true))
    }

    @Test fun theWiringReadsTheToggleEverywhereItMustBe() {
        val sv = src("ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java")
        assertTrue(sv.contains("AlwaysOnSuggestions.overrideShowingSuggestions(mSuggestionsAlwaysOn"))
        assertTrue(sv.contains("AlwaysOnSuggestions.incognito(mSuggestionsAlwaysOn"))
        assertTrue(sv.contains("prefs.getBoolean(AlwaysOnSuggestions.PREF, AlwaysOnSuggestions.DEFAULT)"))
        assertTrue(src("ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard/latin/ImeAutofillController.kt").contains("mSuggestionsAlwaysOn"))
    }

    /** The Configs toggle: the first row of Configs (above every other entry) and drawn, and in Text correction above the granular suggestion settings. */
    @Test fun theConfigsToggleIsFirstAndAboveTheGranularSettings() {
        assertEquals("suggestions_always_on", keyboardConfigsRows.first())
        assertTrue(keyboardConfigsRows.containsAll(listOf("android_settings", "update", "about", "host_extras", "all_settings")))
        val chrome = src("ac_cloud-keyboard/app/src/main/java/com/diegonmarcos/cloudkeyboard/KeyboardChrome.kt")
        assertTrue(chrome.contains("SuggestionsAlwaysOnRow()"))
        assertTrue(chrome.contains("AlwaysOnSuggestions.DEFAULT"))
        val tc = src("ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt")
        val items = tc.substring(tc.indexOf("val items = listOf("))
        val at = items.indexOf("AlwaysOnSuggestions.PREF")
        assertTrue(at > 0)
        listOf("PREF_SHOW_SUGGESTIONS", "PREF_ALWAYS_SHOW_SUGGESTIONS", "PREF_KEY_USE_PERSONALIZED_DICTS", "PREF_BIGRAM_PREDICTIONS").forEach {
            assertTrue("$it stays", items.contains("Settings.$it"))
            assertTrue("toggle above $it", at < items.indexOf("Settings.$it"))
        }
    }
}
