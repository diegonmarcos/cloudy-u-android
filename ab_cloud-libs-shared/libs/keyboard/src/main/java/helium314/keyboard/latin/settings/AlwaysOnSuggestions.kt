// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.settings

import android.text.InputType

/**
 * #1990 "Make Suggestions Always on" (Configs, ON by default): word suggestions are never silently suppressed by an
 * app's field flags (password, no-suggestions, no-personalised-learning, web edit) and the dictionaries learn from every
 * field. A clearly labelled, user-controllable toggle on the owner's own device; with it OFF every rule below is the
 * keyboard's prior behaviour (HeliBoard's per-field suppression). Pure, so the decisions are JVM-testable.
 */
object AlwaysOnSuggestions {
    const val PREF = "suggestions_always_on"
    const val DEFAULT = true

    /**
     * Whether the strip may show suggestions although the field asked for none. On: yes, in every field. Off: the prior rule,
     * the field may be overridden ([mayOverride], false for passwords), the "always show" preference is on, and it is not a
     * web edit field while "except web text" is on.
     */
    @JvmStatic
    fun overrideShowingSuggestions(alwaysOn: Boolean, mayOverride: Boolean, alwaysShowPref: Boolean, exceptWebText: Boolean, inputType: Int): Boolean {
        if (alwaysOn) return true
        val web = (inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        return mayOverride && alwaysShowPref && (!web || !exceptWebText)
    }

    /**
     * Whether nothing is learnt (incognito). On: only the user's own "always incognito" preference stops learning, so password,
     * no-personalised-learning and autofill-suppressed fields are learnt too. Off: any of those field flags forces incognito.
     */
    @JvmStatic
    fun incognito(alwaysOn: Boolean, alwaysIncognitoPref: Boolean, noLearning: Boolean, passwordField: Boolean, autofillSuppressed: Boolean): Boolean =
        alwaysIncognitoPref || (!alwaysOn && (noLearning || passwordField || autofillSuppressed))
}
