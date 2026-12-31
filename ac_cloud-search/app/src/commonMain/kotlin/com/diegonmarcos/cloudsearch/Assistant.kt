package com.diegonmarcos.cloudsearch

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsearch.core.SearchConfig

/**
 * The chat of libs:ai as the shared screens use it. libs:ai is named only in src/assistant/kotlin, which both targets compile:
 * the one implementation is ui/AssistantPages.kt's SearchAssistant.
 */
interface Assistant {
    /** An answer is on its way; read as Compose state. */
    val sending: Boolean
    /** A new conversation. */
    fun fresh()
    suspend fun send(ask: String)

    /** The Search page's AI Chat. */
    @Composable fun Page(v: SearchConfig.Vertical)
    /** The chat sessions drawer's body. */
    @Composable fun Sessions(onPicked: () -> Unit)
    /** Research's Models page: the model catalogue. */
    @Composable fun Catalogue(modifier: Modifier, onClose: () -> Unit)
}
