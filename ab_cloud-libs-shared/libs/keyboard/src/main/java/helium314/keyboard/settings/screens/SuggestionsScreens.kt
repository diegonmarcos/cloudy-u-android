// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.SuggestionSettingsDecl
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.latin.utils.NextScreenIcon

/**
 * #1992 Writer > Configs Writer > Suggestions: every suggestion, correction and learning setting on one page, the #1990 always-on toggle first.
 * The same settings (same keys, same stored values) as Text correction, which keeps working; this is a second display, nothing moved or removed.
 */
@Composable
fun SuggestionsScreen(onClickBack: () -> Unit) {
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_category_suggestions),
        settings = SuggestionSettingsDecl.ITEMS,
    )
}

/**
 * #1992 the suggestion learning tools: the learned-words manager (add, view and delete words: the personal dictionary), the per-field learning
 * controls, and the declared list of learning sources with their live state.
 */
@Composable
fun SuggestionLearningScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.suggestion_learning_title),
        settings = emptyList(),
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.suggestion_learning_words), Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleSmall)
                // the user dictionary / learned-words manager: the personal dictionary, per language (add, view, delete)
                SettingsActivity.settingsContainer[SettingsWithoutKey.EDIT_PERSONAL_DICTIONARY]?.Preference()
                Text(stringResource(R.string.suggestion_learning_controls), Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleSmall)
                SuggestionSettingsDecl.LEARNING_KEYS.forEach { SettingsActivity.settingsContainer[it]?.Preference() }
                Text(stringResource(R.string.suggestion_learning_sources), Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleSmall)
                SuggestionSettingsDecl.SOURCES.forEach { s ->
                    val state = s.prefKey?.let { if (prefs.getBoolean(it, s.default)) "On" else "Off" } ?: "Always on"
                    Column(Modifier.fillMaxWidth().padding(16.dp, 6.dp)) {
                        Text("${s.label}: $state", style = MaterialTheme.typography.bodyLarge)
                        Text(s.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
    )
}
