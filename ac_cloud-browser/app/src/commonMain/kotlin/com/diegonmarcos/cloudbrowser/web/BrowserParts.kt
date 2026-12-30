package com.diegonmarcos.cloudbrowser.web

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** A small filled action; dimmed and inert when [enabled] is false. */
@Composable
internal fun Chip(label: String, enabled: Boolean = true, selected: Boolean = false, tag: String = "", onClick: () -> Unit) {
    val p = LocalKitPalette.current
    Text(
        label, color = if (enabled) p.textPrimary else p.textSecondary, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) p.surfaceSelected else p.surface)
            .clickable(enabled = enabled, onClick = onClick).testTag(tag).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
internal fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** One dense row: a title, a second line, and an optional action at the end. */
@Composable
internal fun Line(title: String, sub: String = "", action: String = "", onAction: () -> Unit = {}, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = p.textSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (action.isNotEmpty()) Chip(action, onClick = onAction)
    }
}

internal fun LazyListScope.heading(title: String) = item { Text(title.uppercase(), color = LocalKitPalette.current.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp)) }

@Composable
internal fun Listing(tag: String, content: LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize().testTag(tag), content = content)

/** A one-line entry that hands its text over on the keyboard's Go. */
@Composable
internal fun Entry(hint: String, initial: String, tag: String, onGo: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            text, { text = it }, singleLine = true, label = { Text(hint) }, modifier = Modifier.weight(1f).testTag(tag),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onGo(text) }),
        )
        Chip("Go") { onGo(text) }
    }
}
