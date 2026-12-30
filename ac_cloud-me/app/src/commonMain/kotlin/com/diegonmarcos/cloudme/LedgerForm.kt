package com.diegonmarcos.cloudme

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.health.Pill

/** The add and edit form of one ledger record: one control per declared field; [image] draws a field of type image (the phone's). */
@Composable
internal fun LedgerForm(
    def: LedgerDef, initial: Rec, onCancel: () -> Unit, onSave: (Rec) -> Unit,
    image: @Composable (LedgerField, Rec, (String) -> Unit) -> Unit = { _, _, _ -> },
) {
    var values by remember(def.collection, initial) { mutableStateOf<Rec>(initial) }
    var errors by remember(def.collection) { mutableStateOf<Map<String, String>>(emptyMap()) }
    for (f in def.fields) {
        if (f.type == "choice") {
            Text(f.label, color = MeColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                f.options.forEach { option -> Pill(option, option == values[f.id]) { values = values + (f.id to option) } }
            }
        } else if (f.type == "image") {
            image(f, values) { values = values + (f.id to it) }
        } else {
            OutlinedTextField(
                value = values[f.id].orEmpty(), onValueChange = { values = values + (f.id to it) }, singleLine = true,
                label = { Text(f.label + if (f.type == "date") " (yyyy-mm-dd)" else "") },
                keyboardOptions = KeyboardOptions(keyboardType = if (f.type == "money" || f.type == "number") KeyboardType.Decimal else KeyboardType.Text),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MeColors.text, unfocusedTextColor = MeColors.text, cursorColor = MeColors.primary,
                    focusedBorderColor = MeColors.primary, unfocusedBorderColor = MeColors.outline,
                    focusedLabelColor = MeColors.primary, unfocusedLabelColor = MeColors.textDim),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("me:ledger:field:${def.collection}:${f.id}"),
            )
        }
        errors[f.id]?.let { Text(it, color = Color(0xFFF43F5E), fontSize = 12.sp) }
    }
    Row {
        Pill("Save", true, MeColors.primary) {
            val e = LedgerRules.validate(def, values)
            errors = e
            if (e.isEmpty()) onSave(LedgerRules.clean(def, values))
        }
        Pill("Cancel", false) { onCancel() }
    }
}
