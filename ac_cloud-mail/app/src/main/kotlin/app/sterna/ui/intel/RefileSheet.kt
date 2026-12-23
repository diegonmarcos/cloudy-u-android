package app.sterna.ui.intel

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.sterna.R
import app.sterna.container
import app.sterna.intel.IntelFolder
import app.sterna.intel.IntelRepository.Result
import app.sterna.intel.Refile
import app.sterna.ui.theme.MailMetrics
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * #2214 M9 Refile, from the reader's overflow menu (the reader the Sender, Proj and Pipes pages open): the declared Smart Folders
 * per axis, from `/v1/taxonomy`, with "Why this folder" (tier 1's decision for this mail). A pick sends ONE keyword on ONE axis
 * ([Refile.body]); the service marks it manual and the sorter files the mail by it. Never a mailbox move from here.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RefileSheet(emailId: String, onDismiss: () -> Unit) {
    val repo = (LocalContext.current.applicationContext as Application).container.intel
    val scope = rememberCoroutineScope()
    var folders by remember { mutableStateOf<Load<List<IntelFolder>>>(Load.Loading) }
    var why by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(emailId) {
        folders = when (val r = repo.taxonomy()) {
            is Result.Ok -> Load.Ok(r.value)
            is Result.Failed -> Load.Failed(r.type, r.message)
        }
        why = when (val c = repo.classification(emailId)) {
            is Result.Ok -> whyText(c.value)
            is Result.Failed -> c.type
        }
    }
    val doneText = stringResource(R.string.intel_refile_done)
    val failedText = stringResource(R.string.intel_refile_failed)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = MailMetrics.s24)) {
            Text(
                stringResource(R.string.intel_refile_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = MailMetrics.s24, vertical = MailMetrics.s8),
            )
            Text(
                stringResource(R.string.intel_why) + ": " + (why ?: stringResource(R.string.intel_loading)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MailMetrics.s24),
            )
            note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = MailMetrics.s24, vertical = MailMetrics.s8))
            }
            when (val f = folders) {
                is Load.Ok -> Refile.axes(f.value).forEach { axis ->
                    Text(
                        axis,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = MailMetrics.s24, end = MailMetrics.s24, top = MailMetrics.s16, bottom = MailMetrics.s4),
                    )
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = MailMetrics.s24), horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
                        Refile.choices(f.value, axis).forEach { folder ->
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        note = when (val r = repo.refile(emailId, folder)) {
                                            is Result.Ok -> doneText.format(folder.name)
                                            is Result.Failed -> failedText.format("${r.type} ${r.message}".trim())
                                        }
                                    }
                                },
                                label = { Text(folder.name.ifBlank { folder.code }) },
                            )
                        }
                    }
                }
                is Load.Failed -> Text(
                    stringResource(R.string.intel_unreachable, "${f.type}: ${f.message}"),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = MailMetrics.s24, vertical = MailMetrics.s8),
                )
                else -> Unit
            }
        }
    }
}

/** "Why this folder", in one line: tier 1's label, its confidence, the model version and whether tier 0 agrees. */
internal fun whyText(c: JSONObject): String {
    val label = c.optString("label").ifBlank { "-" }
    val conf = c.optDouble("confidence").takeUnless { it.isNaN() }?.let { "%.2f".format(it) } ?: "-"
    val tier0 = if (c.isNull("tier0")) "no tier 0 rule" else "tier 0: ${c.optString("tier0")}"
    return "tier 1 $label ($conf, v${c.optString("version", "-")}, ${c.optString("applied", "shadow")}); $tier0"
}
