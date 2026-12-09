package com.diegonmarcos.cloudagenda.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudagenda.R

object NewTaskTags {
    const val SHEET = "new_task_sheet"
    const val TITLE = "new_task_title"
    const val DETAILS = "new_task_details"
    const val MAIL = "new_task_mail"
    const val SAVE = "new_task_save"
    const val CANCEL = "new_task_cancel"
}

/**
 * #2064 the New task sheet for a task Cloud Mail handed over (Add to a Task): title and details prefilled and editable,
 * the mail shown as the attachment it will become, the target the selected list (else Inbox). Nothing is saved until
 * Add; Cancel drops the offer.
 */
@Composable
fun NewTaskSheet(controller: TasksController) {
    val offer = controller.incomingTask ?: return
    var title by remember(offer) { mutableStateOf(offer.title) }
    var details by remember(offer) { mutableStateOf(offer.details) }
    val snap = controller.snapshot
    val list = snap.list(controller.selectedListId)
    val target = list?.let { l -> listOfNotNull(snap.projects.firstOrNull { it.id == l.projectId }?.name, l.name).joinToString(" / ") }
        ?: stringResource(R.string.new_task_inbox)
    SheetDialog(
        title = stringResource(R.string.new_task_title),
        onDismiss = controller::dismissTask,
        modifier = Modifier.testTag(NewTaskTags.SHEET),
        actions = {
            TextButton(onClick = controller::dismissTask, modifier = Modifier.testTag(NewTaskTags.CANCEL)) { Text(stringResource(R.string.new_task_cancel)) }
            TextButton(
                onClick = { controller.saveIncomingTask(list?.id.orEmpty(), title, details) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag(NewTaskTags.SAVE),
            ) { Text(stringResource(R.string.new_task_add)) }
        },
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it.take(200) }, label = { Text(stringResource(R.string.new_task_field_title)) }, singleLine = true,
                modifier = Modifier.testTag(NewTaskTags.TITLE))
            OutlinedTextField(details, { details = it.take(2000) }, label = { Text(stringResource(R.string.new_task_field_details)) }, minLines = 2, maxLines = 6,
                modifier = Modifier.testTag(NewTaskTags.DETAILS))
            if (offer.mailRef != null) {
                Text(stringResource(R.string.new_task_mail, offer.mailLabel.ifBlank { "Mail" }), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag(NewTaskTags.MAIL))
            }
            offer.due?.let { Text(stringResource(R.string.new_task_due, it.toString()), style = MaterialTheme.typography.bodySmall) }
            Text(stringResource(R.string.new_task_list, target), style = MaterialTheme.typography.labelLarge)
        }
    }
}
