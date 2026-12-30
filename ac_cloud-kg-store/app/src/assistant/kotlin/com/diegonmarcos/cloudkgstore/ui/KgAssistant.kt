package com.diegonmarcos.cloudkgstore.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudkgstore.str
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiSessionsPanel
import com.diegonmarcos.superapp.ai.AiSettingsPickers
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.ai.materialAiTheme

/** The assistant's look: the fleet AI default (Material colours) with Markdown answers on, in this app's words. */
@Composable
fun kgAiTheme(): AiTheme = materialAiTheme(
    AiStrings(
        title = str("app_name"),
        hello = str("chat_hello"),
        helloSub = str("chat_hello_sub"),
        askAnything = str("chat_hint"),
        send = str("chat_send"),
        chatError = str("chat_failed"),
    ),
).copy(markdown = true)

@Composable
fun KgAssistantPage(chat: AiChatState, suggestions: List<String>, modifier: Modifier) = AiChatPage(chat, kgAiTheme(), modifier, suggestions = suggestions)

@Composable
fun KgAssistantSessions(chat: AiChatState, onPicked: () -> Unit) = AiSessionsPanel(chat, kgAiTheme(), onPicked = onPicked)

@Composable
fun KgModelPickers(chat: AiChatState) = AiSettingsPickers(chat, kgAiTheme())
