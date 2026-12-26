package com.x8bit.bitwarden.ui.platform.feature.settings

import com.bitwarden.ui.platform.resource.BitwardenDrawable
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.util.Text
import com.bitwarden.ui.util.asText

/**
 * Enum representing the settings rows, such as "account security" or "vault".
 *
 * @property text The [Text] of the string that represents the label of each setting.
 * @property testTag The value that should be set for the test tag. This is used in Appium testing.
 */
enum class Settings(
    val text: Text,
    val vectorIconRes: Int,
    val testTag: String,
) {
    ACCOUNT_SECURITY(
        text = BitwardenString.account_security.asText(),
        vectorIconRes = BitwardenDrawable.ic_locked,
        testTag = "AccountSecuritySettingsButton",
    ),
    AUTO_FILL(
        text = BitwardenString.autofill_noun.asText(),
        vectorIconRes = BitwardenDrawable.ic_check_mark,
        testTag = "AutofillSettingsButton",
    ),
    VAULT(
        text = BitwardenString.vault.asText(),
        vectorIconRes = BitwardenDrawable.ic_vault_thin,
        testTag = "VaultSettingsButton",
    ),
    APPEARANCE(
        text = BitwardenString.appearance.asText(),
        vectorIconRes = BitwardenDrawable.ic_paintbrush,
        testTag = "AppearanceSettingsButton",
    ),
    PLAN(
        text = BitwardenString.plan.asText(),
        vectorIconRes = BitwardenDrawable.ic_plan,
        testTag = "PlanSettingsButton",
    ),
    OTHER(
        text = BitwardenString.other.asText(),
        vectorIconRes = BitwardenDrawable.ic_filter,
        testTag = "OtherSettingsButton",
    ),
    ABOUT(
        text = BitwardenString.about.asText(),
        vectorIconRes = BitwardenDrawable.ic_info_circle,
        testTag = "AboutSettingsButton",
    ),
}
