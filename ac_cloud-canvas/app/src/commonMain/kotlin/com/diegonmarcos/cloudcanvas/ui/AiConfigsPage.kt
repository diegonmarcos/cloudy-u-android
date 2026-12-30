package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcanvas.enhance.EnhanceHost
import com.diegonmarcos.cloudcanvas.enhance.KeyState
import com.diegonmarcos.cloudcanvas.enhance.Task
import com.diegonmarcos.cloudcanvas.models.ImageModel
import com.diegonmarcos.cloudcanvas.models.ImageModels

/**
 * Configs > AI: the OpenRouter key (own override in encrypted storage, else the fleet Account's), a model per task from the catalogue's image models,
 * and the output quality, size and cost cap. Registered as an own tab of the fleet Configs strip (FleetConfigsExtensions).
 */
@Composable
fun AiConfigsPage(host: EnhanceHost, modifier: Modifier = Modifier) {
    val lib = host.presets()
    var models by remember { mutableStateOf<List<ImageModel>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf("checking") }
    var entry by remember { mutableStateOf("") }
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(Unit) { models = ImageModels.parse(host.catalogue()) }
    LaunchedEffect(tick) {
        val r = host.keyState()
        source = when (r.source) {
            KeyState.Source.OWN -> "Using this app's own key " + r.key
            KeyState.Source.FLEET -> "Using the fleet Account's OpenRouter key (held by the fleet's AI engine; this app never reads it)"
            KeyState.Source.NONE -> "No key yet (" + r.why + ")"
        }
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("OpenRouter key", color = ink, fontSize = 15.sp)
        Text(source, color = dim, fontSize = 12.sp)
        OutlinedTextField(
            value = entry, onValueChange = { entry = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Own key (overrides the fleet key)") }, visualTransformation = PasswordVisualTransformation(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { host.saveOwnKey(entry); entry = ""; tick++ }, enabled = entry.isNotBlank()) { Text("Save key") }
            TextButton(onClick = { host.clearOwnKey(); tick++ }, enabled = host.hasOwnKey()) { Text("Use the fleet key") }
        }
        if (host.onDevice) Text("Stored encrypted on this phone, masked, never logged and never exported.", color = dim, fontSize = 11.sp)
        else Text("Kept by this browser for this site only (or for this session where it may not store secrets), never logged and never exported.", color = dim, fontSize = 11.sp)
        // #2476 the setting behind the first-run prompt: allow or take back sending pictures through the fleet's engine
        host.pictureConsent?.let { consent -> TextButton(onClick = consent) { Text("Picture consent") } }

        Text("Model per task", color = ink, fontSize = 15.sp)
        if (models.isEmpty()) Text("The fleet model catalogue lists no image models.", color = dim, fontSize = 12.sp)
        Task.entries.forEach { task ->
            Text(task.label, color = if (task.available) ink else dim, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                val current = host.choices.model(task) ?: models.firstOrNull()?.id
                models.forEach { m ->
                    FilterChip(
                        selected = current == m.id, enabled = task.available,
                        onClick = { host.choices.setModel(task, m.id); tick++ }, label = { Text(m.name) },
                    )
                }
            }
        }

        val l = lib
        Text("Output quality", color = ink, fontSize = 15.sp)
        if (l == null) Text("The presets are served by Cloud Store; open Cloud Store once.", color = dim, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            l?.qualities?.forEach { q ->
                FilterChip(selected = l.quality(host.choices.quality)?.id == q.id, onClick = { host.choices.quality = q.id; tick++ }, label = { Text(q.label) })
            }
        }
        Text("Output size", color = ink, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            l?.sizes?.forEach { s ->
                FilterChip(selected = l.size(host.choices.size)?.id == s.id, onClick = { host.choices.size = s.id; tick++ }, label = { Text(s.label) })
            }
        }
        Text("Cost cap per run", color = ink, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            val cur = host.choices.costCap(l?.defaultCostCapUsd ?: 0.25)
            l?.costCapsUsd?.forEach { c ->
                FilterChip(selected = cur == c, onClick = { host.choices.setCostCap(c); tick++ }, label = { Text(usd(c, 2)) })
            }
        }
    }
}
