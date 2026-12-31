package com.diegonmarcos.cloudsearch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiSessionsPanel
import com.diegonmarcos.superapp.ai.AiSettingsPickers
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiTheme

/** Cloud > Assistant: the fleet AI look with Markdown answers, in the knowledge graph's words. */
@Composable
private fun kgAiTheme(): AiTheme = aiTheme().let { t ->
    t.copy(
        markdown = true,
        strings = AiStrings(
            title = str("app_name"), hello = str("chat_hello"), helloSub = str("chat_hello_sub"),
            askAnything = str("chat_hint"), send = str("chat_send"), chatError = str("chat_failed"),
        ),
    )
}

/** The assistant over the dataset's prompt and MCPs, with its sessions (new, open, rename, delete) behind the Sessions chip. */
@Composable
fun KgAskPage(chat: AiChatState, suggestions: List<String>, modifier: Modifier) {
    var sessions by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        Chip(str("sessions"), "kg_sessions", icon = "ph_list_dashes") { sessions = !sessions }
        if (sessions) AiSessionsPanel(chat, kgAiTheme(), onPicked = { sessions = false })
        else AiChatPage(chat, kgAiTheme(), Modifier.weight(1f), suggestions = suggestions)
    }
}

@Composable
fun KgModelPickers(chat: AiChatState) = AiSettingsPickers(chat, kgAiTheme())
