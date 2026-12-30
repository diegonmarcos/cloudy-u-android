package com.diegonmarcos.cloudsearch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.diegonmarcos.superapp.modelcatalogue.CatalogueFetch
import com.diegonmarcos.superapp.ai.AiTags
import com.diegonmarcos.superapp.ai.AiModelCatalogue
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.cloudsearch.Assistant
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.Templates
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiColors
import com.diegonmarcos.superapp.ai.AiEngine
import com.diegonmarcos.superapp.ai.AiIcons
import com.diegonmarcos.superapp.ai.AiMetrics
import com.diegonmarcos.superapp.ai.AiSessionsPanel
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.ai.AiType

/** The Search page's AI Chat: the shell's assistant, which this file draws with libs:ai. */
@Composable
fun AssistantPage(v: SearchConfig.Vertical) = LocalState.current.assistant.Page(v)

/** [Assistant] over libs:ai, on the platform's chat host and its one network door for the catalogue's prices. */
class SearchAssistant(val chat: AiChatState, private val catalogueFetch: CatalogueFetch) : Assistant {
    override val sending: Boolean get() = chat.sending
    override fun fresh() = chat.fresh()
    override suspend fun send(ask: String) = chat.send(ask)

    /**
     * The mockup's one Search page (renderUnifiedSearchChat), drawn by libs:ai (#823, shared
     * with Cloud Browser): Sessions and the model on top; until the chat has a message, its
     * #initial-search-view - the greeting and one box per declared engine (each opens that engine's
     * own results in cloud-browser) - then the conversation in the same place. The Gemini-style input
     * is pinned above the nav the whole time. There is no second page: the search vertical declares
     * this one subpage (test-search-shell.sh S12). This app hands it the glass theme and its words.
     */
    @Composable
    override fun Page(v: SearchConfig.Vertical) {
        val state = LocalState.current
        // With the keyboard up the nav is gone (SearchShell), so the input sits right on the keyboard.
        val bottom = if (imeOpen()) Metrics.small else Metrics.contentBottom
        // The Model button opens libs:ai's full Model Catalogue and the Task button its Task Catalogue; the prices ride this app's one network door.
        AiChatPage(
            chat,
            engines = state.cfg.engines.map { AiEngine(it.id, it.label, it.icon, it.accent) },
            query = { e, q -> state.cfg.engines.firstOrNull { it.id == e.id }?.let { Templates.fill(it.url, q, state.cfg.city(state.city)) } },
            theme = aiTheme(),
            modifier = Modifier.padding(top = Metrics.contentTop, bottom = bottom),
            catalogueFetch = catalogueFetch,
        ) {
            Chip(str("sessions"), Tags.SESSIONS, icon = "ph_list_dashes") { state.menu = Menu.SESSIONS }
        }
    }

    @Composable
    override fun Sessions(onPicked: () -> Unit) = AiSessionsPanel(chat, aiTheme(), onPicked = onPicked)

    @Composable
    override fun Catalogue(modifier: Modifier, onClose: () -> Unit) = AiModelCatalogue(chat, aiTheme(), catalogueFetch, modifier, onClose = onClose)
}

/** The chat's own state, as the shell tests read it. */
val SearchState.chat: AiChatState get() = (assistant as SearchAssistant).chat

/** libs:ai's own test tags, under this app's Tags as the shell tests read them. */
val Tags.CHAT_INPUT: String get() = AiTags.CHAT_INPUT
val Tags.CHAT_SEND: String get() = AiTags.CHAT_SEND
val Tags.DRAWER_NEW: String get() = AiTags.DRAWER_NEW
val Tags.MODEL: String get() = AiTags.MODEL
val Tags.WEB: String get() = AiTags.WEB
fun Tags.engine(id: String): String = AiTags.engine(id)

/** The glass theme, Metrics, Type, Phosphor icons and this app's strings, as libs:ai takes them. */
@Composable
fun aiTheme(): AiTheme {
    val g = LocalGlass.current
    return AiTheme(
        colors = AiColors(
            text = g.text, text2 = g.text2, accent = g.accent, negative = g.negative,
            field = g.field, tile = g.tile, tileBorder = g.tileBorder, chatBar = g.chatBar, glassBorder = g.glassBorder,
            userBubble = g.userBubble, onUserBubble = g.onUserBubble, onAi = g.onIsland, ai = g.ai,
        ),
        metrics = AiMetrics(
            hairline = Metrics.hairline, tiny = Metrics.tiny, small = Metrics.small, gap = Metrics.gap, gutter = Metrics.gutter,
            cardRadius = Metrics.cardRadius, cardPad = Metrics.cardPad, chipGap = Metrics.chipGap,
            aiAvatar = Metrics.aiAvatar, robot = Metrics.robot, engineGap = Metrics.engineGap,
            chatBarRadius = Metrics.chatBarRadius, sendButton = Metrics.sendButton,
            bubbleRadius = Metrics.bubbleRadius, bubbleTail = Metrics.bubbleTail, bubblePadH = Metrics.bubblePadH, bubblePadV = Metrics.bubblePadV,
            bubbleMaxFraction = Metrics.BUBBLE_MAX_FRACTION, modelMaxWidth = Metrics.modelMaxWidth,
            iconXs = Metrics.iconXs, iconSm = Metrics.iconSm, icon = Metrics.icon, iconLg = Metrics.iconLg,
        ),
        type = AiType(label = Type.label, small = Type.small, chat = Type.chat, greeting = Type.greeting,
            greetingSub = Type.greetingSub, chatInput = Type.chatInput),
        strings = AiStrings(
            searchTheWeb = str("search_the_web"), searchWith = str("search_with"),
            webSearch = str("web_search"), webNative = str("web_native"),
            free = str("free"), modelsUnavailable = str("models_unavailable"),
            newChat = str("new_chat"), searchingWeb = str("searching_web"),
            thinking = str("thinking"), sources = str("sources"),
            chatError = str("chat_error"), askAnything = str("ask_anything"),
            send = str("send"),
        ),
        icon = { name, size, tint, description -> Ph(phosphor(name), size, tint, description) },
        // .search-container.rounded-2xl.shadow-lg, input !border-none !bg-gray-800/40: an engine box.
        engineField = { e, value, onValue, placeholder, tag, onSearch ->
            GlassField(
                value, onValue, placeholder, tag, Modifier.shadow(Metrics.engineShadow, RoundedCornerShape(Metrics.engineRadius)),
                icon = IconCatalog.res(e.icon), iconTint = namedColor(e.accent),
                radius = Metrics.engineRadius, fill = g.tile, bordered = false, onSearch = onSearch,
            )
        },
    )
}

/** The page's icon names, drawn from this app's Phosphor set. */
private fun phosphor(name: String): String = when (name) {
    AiIcons.ROBOT -> "ph_robot"
    AiIcons.GLOBE -> "ph_globe"
    AiIcons.CARET_DOWN -> "ph_caret_down"
    AiIcons.PLUS_CIRCLE -> "ph_plus_circle"
    else -> "ph_arrow_up"
}
