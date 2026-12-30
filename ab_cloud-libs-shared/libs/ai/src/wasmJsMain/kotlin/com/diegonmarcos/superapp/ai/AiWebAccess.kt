package com.diegonmarcos.superapp.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** The web page's access row above the chat: the fleet bearer that signs the gateway calls ([AiWeb.bearer]). */
@Composable
fun AiWebAccess(modifier: Modifier = Modifier) {
    var held by remember { mutableStateOf(AiWeb.bearer().isNotEmpty()) }
    var typed by remember { mutableStateOf("") }
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        OutlinedTextField(
            typed, { typed = it }, Modifier.weight(1f), singleLine = true, visualTransformation = PasswordVisualTransformation(),
            label = { Text(if (held) "Fleet bearer: kept in this browser" else "Fleet bearer: needed by the gateway") },
        )
        TextButton(onClick = { AiWeb.saveBearer(typed); typed = ""; held = AiWeb.bearer().isNotEmpty() }) {
            Text(if (typed.isBlank() && held) "Forget" else "Save")
        }
    }
}
