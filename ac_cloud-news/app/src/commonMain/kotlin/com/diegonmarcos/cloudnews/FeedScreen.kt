package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlinx.coroutines.flow.filterNotNull

/** #2490 the News tab: source and channel rows, then the channel as RSS rows, posts or a card deck, or its trends. */
@Composable
fun FeedScreen(
    host: DemoHost, state: FeedState, dark: Boolean, images: Boolean, modifier: Modifier = Modifier, page: String = PAPERS, onPage: (String) -> Unit = {},
) {
    val colors = remember(dark) { NewsColors(dark) }
    val scope = rememberCoroutineScope()
    val actions = remember(host, state) { FeedActions(host, state, scope) }
    var picking by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<CalendarRequest?>(null) }
    var detail by remember { mutableStateOf<GdeltArticle?>(null) }
    LaunchedEffect(actions, page) {
        if (state.page != page) {
            state.page = page
            state.items = emptyList()
            state.trends = false
        }
        actions.load()
        // a linked channel may belong to the other sub-page: open it before the page changes and restarts this
        state.linked?.let { actions.openLinked(it) }
        if (state.page != page) onPage(state.page)
        snapshotFlow { state.linked }.filterNotNull().collect { actions.openLinked(it) }
    }
    val wire = page == GDELT
    val view = if (wire) state.wireView.takeIf { it == FeedView.TWEETS || it == FeedView.CARDS } ?: FeedView.RSS else state.view
    val open: (GdeltArticle) -> Unit = { detail = it }
    fun drill(f: WireFilters) {
        actions.filter(f)
        if (!wire) onPage(GDELT)
    }

    Box(modifier.fillMaxSize().background(colors.page)) {
        if (page == SENTIMENT) {
            Column(Modifier.fillMaxSize()) {
                state.error?.let { Banner(it, colors) }
                Box(Modifier.weight(1f).fillMaxWidth()) { SentimentScreen(state, actions, colors, ::drill, open) }
            }
        } else Column(Modifier.fillMaxSize()) {
            FeedHeader(state, actions, colors, wire, view)
            if (!wire) SourceRow(state, actions, colors)
            ChannelRow(state, actions, colors) { picking = true }
            if (!state.trends) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = colors.textSecondary, trackColor = colors.border)
                state.refreshError?.let { Banner(it, colors) }
            }
            // the filters scroll away with the list; the card deck keeps its height for the card
            val filters: @Composable () -> Unit = {
                if (wire) Column {
                    WireFilterRows(state, colors, actions::filter)
                    Text(
                        "${state.shown(host.now()).size}${GdeltText.REPORTS}" + if (state.filters.narrowed) " · ${GdeltText.CLEAR}" else "",
                        Modifier.clickable { actions.filter(WireFilters()) }.padding(horizontal = 24.dp, vertical = 2.dp), color = colors.textMuted, fontSize = 11.sp,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.trends -> TrendsView(state, actions, colors)
                    view == FeedView.CARDS -> CardsView(state, actions, images, colors, open) { sheet = it }
                    wire && view == FeedView.RSS -> WireList(state, actions, colors, open, filters)
                    else -> ArticleList(state, actions, images, colors, view, open, filters)
                }
            }
        }
        if (picking) ChannelPicker(state, actions, colors) { picking = false }
        detail?.let { a ->
            DetailSheet(
                a, actions, colors, state.source?.channels?.firstOrNull { it.id == state.channelId }?.label.orEmpty(), ::drill,
                onCalendar = { detail = null; sheet = CalendarRequest(a) {} },
            ) { detail = null }
        }
        sheet?.let { CalendarSheet(it, actions, colors) { sheet = null } }
    }
}

@Composable
private fun FeedHeader(state: FeedState, actions: FeedActions, colors: NewsColors, wire: Boolean, view: FeedView) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (wire) GdeltText.WIRE_TITLE else GdeltText.PAPERS_TITLE, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(if (wire) GdeltText.WIRE_LEAD else GdeltText.PAPERS_LEAD + FeedText.RSS + GdeltText.PAPERS_TAIL, color = colors.textMuted, fontSize = 11.sp)
        }
        Text("↻", Modifier.clickable { actions.refreshNow() }.padding(12.dp).semantics { contentDescription = GdeltText.REFRESH }, color = colors.text, fontSize = 18.sp)
    }
    if (!state.trends) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp).clip(CircleShape).background(colors.surfaceStrong).padding(2.dp)) {
            val views = if (wire) listOf(FeedView.RSS, FeedView.TWEETS, FeedView.CARDS) else FeedView.entries
            views.forEach { v ->
                val on = v == view
                Text(
                    if (wire && v == FeedView.RSS) GdeltText.WIRE else v.label,
                    Modifier.clip(CircleShape).background(if (on) colors.fill else colors.surfaceStrong).clickable { if (wire) actions.wireView(v) else actions.view(v) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = if (on) colors.fillText else colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    state.error?.let { Banner(it, colors) }
}

@Composable
private fun Banner(text: String, colors: NewsColors) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(colors.errorBg).padding(12.dp),
        color = colors.errorText, fontSize = 13.sp,
    )
}

/** [strong] is the source row's filled pill; the channel row's is outlined. */
@Composable
fun FeedPill(label: String, on: Boolean, strong: Boolean, colors: NewsColors, onClick: () -> Unit) {
    val fill = when {
        on && strong -> colors.fill
        on -> colors.surfaceStrong
        else -> colors.bg
    }
    Text(
        label,
        Modifier.clip(CircleShape).background(fill).border(1.dp, if (on) colors.textMuted else colors.border, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = if (strong) 14.dp else 11.dp, vertical = if (strong) 7.dp else 5.dp),
        color = if (on && strong) colors.fillText else if (on) colors.text else colors.textSecondary,
        fontSize = if (strong) 13.sp else 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

@Composable
fun PillRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun SourceRow(state: FeedState, actions: FeedActions, colors: NewsColors) {
    // the GDELT source has its own sub-page
    PillRow { state.sources.filter { it.kind != GDELT && "tone" !in it.capabilities }.forEach { s -> FeedPill(s.label, s.id == state.sourceId, true, colors) { actions.source(s.id) } } }
}

@Composable
private fun ChannelRow(state: FeedState, actions: FeedActions, colors: NewsColors, onMore: () -> Unit) {
    val channels = state.source?.channels.orEmpty()
    val inline = channels.size <= CHANNEL_INLINE_MAX
    PillRow {
        FeedPill(FeedText.TRENDS, state.trends, false, colors) { actions.trends() }
        (if (inline) channels else channelShortlist(channels, state.channelId, state.recents)).forEach { c ->
            FeedPill(c.label, !state.trends && c.id == state.channelId, false, colors) { actions.channel(c.id) }
        }
        if (!inline) FeedPill(FeedText.MORE, false, false, colors, onMore)
    }
}

@Composable
private fun ArticleList(
    state: FeedState, actions: FeedActions, images: Boolean, colors: NewsColors, view: FeedView, onOpen: (GdeltArticle) -> Unit, header: @Composable () -> Unit,
) {
    val shown = state.shown(actions.host.now())
    val now = actions.host.now()
    val tone = state.has("tone")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 96.dp)) {
        item { header() }
        if (shown.isEmpty()) {
            item {
                val words = when {
                    state.busy -> FeedText.LOADING
                    state.items.isNotEmpty() -> GdeltText.NO_MATCH
                    state.settled -> FeedText.EMPTY_SETTLED
                    else -> FeedText.EMPTY
                }
                Quiet(words, colors)
            }
        }
        items(shown) { a ->
            when (view) {
                FeedView.TWEETS -> PostRow(a, a.url in state.savedUrls, tone, images, now, colors, actions) { onOpen(a) }
                FeedView.HERO -> HeroCard(a, a.url in state.savedUrls, tone, images, now, colors, actions) { onOpen(a) }
                else -> ArticleRow(a, a.url in state.savedUrls, tone, images, now, colors, actions.host, onOpen = { onOpen(a) }) { actions.toggleSaved(a) }
            }
        }
        if (state.items.isNotEmpty() && state.items.size >= state.limit) {
            item { LoadMore(actions, colors) }
        }
    }
}

@Composable
fun LoadMore(actions: FeedActions, colors: NewsColors) {
    Text(
        FeedText.LOAD_MORE,
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceStrong)
            .clickable { actions.loadMore() }.padding(12.dp),
        color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    )
}

/** The Hero view: the picture across the card, then source, headline, tone, age and bookmark. */
@Composable
private fun HeroCard(a: GdeltArticle, saved: Boolean, tone: Boolean, images: Boolean, now: Long, colors: NewsColors, actions: FeedActions, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp)).clickable(onClick = onOpen),
    ) {
        if (images && a.socialimage.isNotEmpty()) ArticlePicture(a, actions.host, Modifier.fillMaxWidth().height(180.dp).background(colors.surfaceStrong))
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(a.domain.uppercase(), color = colors.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text(a.title, color = colors.text, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (tone) ToneChip(a.tone ?: 0.0, colors)
                Text(relTime(parseSeenDate(a.seendate), now), Modifier.weight(1f), color = colors.textMuted, fontSize = 11.sp)
                Box(Modifier.size(32.dp).clickable { actions.toggleSaved(a) }.semantics { contentDescription = SavedText.SAVE }, contentAlignment = Alignment.Center) {
                    Bookmark(saved, if (saved) colors.text else colors.textMuted)
                }
            }
        }
    }
}

@Composable
fun Quiet(text: String, colors: NewsColors) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 18.dp), color = colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
}

@Composable
fun ToneChip(tone: Double, colors: NewsColors) {
    val (bg, fg) = colors.tones[toneBucket(tone)]
    Text(toneLabel(tone), Modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 2.dp), color = fg, fontSize = 11.sp)
}

/** The posts layout: the source's avatar, then source, age, headline, its picture at full width, tone and bookmark. */
@Composable
private fun PostRow(a: GdeltArticle, saved: Boolean, tone: Boolean, images: Boolean, now: Long, colors: NewsColors, actions: FeedActions, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val avatar = a.sourceImage
            val round = Modifier.size(40.dp).clip(CircleShape)
            if (images && avatar != null) RemotePicture(secureImageUrl(avatar), actions.host, 80, round) { Initials(a.domain, Modifier.fillMaxSize()) }
            else Initials(a.domain, round)
            Column(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(a.domain, color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("·", color = colors.textMuted, fontSize = 12.sp)
                        Text(relTime(parseSeenDate(a.seendate), now), color = colors.textMuted, fontSize = 12.sp)
                    }
                    Text(a.title, Modifier.padding(top = 3.dp), color = colors.text, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                    if (images && a.socialimage.isNotEmpty()) {
                        val shape = Modifier.padding(top = 8.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceStrong)
                        ArticlePicture(a, actions.host, shape)
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tone) ToneChip(a.tone ?: 0.0, colors)
                    Box(Modifier.size(32.dp).clickable { actions.toggleSaved(a) }.semantics { contentDescription = SavedText.SAVE }, contentAlignment = Alignment.Center) {
                        Bookmark(saved, if (saved) colors.text else colors.textMuted)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

/** An article's own picture at any size; a demo article's is its domain's initials. */
@Composable
fun ArticlePicture(a: GdeltArticle, host: NewsHost, modifier: Modifier) {
    if (a.socialimage.startsWith(DEMO_IMAGE)) Initials(a.domain, modifier)
    else RemotePicture(secureImageUrl(a.socialimage), host, 360, modifier) {}
}

/** The overflow path of the channel row: searchable, sectioned by group. */
@Composable
private fun ChannelPicker(state: FeedState, actions: FeedActions, colors: NewsColors, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val sections = pickerSections(state.source?.channels.orEmpty(), query)
    Sheet(FeedText.CHANNELS, colors, onClose) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, colors.border, RoundedCornerShape(10.dp)).padding(12.dp)) {
            if (query.isEmpty()) Text(FeedText.SEARCH, color = colors.textMuted, fontSize = 14.sp)
            BasicTextField(
                query, { query = it }, Modifier.fillMaxWidth().semantics { contentDescription = FeedText.SEARCH },
                textStyle = TextStyle(color = colors.text, fontSize = 14.sp), singleLine = true, cursorBrush = SolidColor(colors.text),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), contentPadding = PaddingValues(16.dp)) {
            if (sections.isEmpty()) item { Quiet(FeedText.NO_MATCH, colors) }
            sections.forEach { (group, channels) ->
                if (group.isNotEmpty()) item { Label(group, colors) }
                items(channels) { c ->
                    Text(
                        c.label, Modifier.fillMaxWidth().clickable { actions.channel(c.id); onClose() }.padding(vertical = 10.dp),
                        color = colors.text, fontSize = 14.sp, fontWeight = if (c.id == state.channelId) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
fun Label(text: String, colors: NewsColors) {
    Text(text.uppercase(), Modifier.padding(top = 14.dp, bottom = 6.dp), color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

/** A bottom sheet over the tab; a tap outside closes it. */
@Composable
fun Sheet(title: String, colors: NewsColors, onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x99000000)).clickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(colors.surface).pointerInput(Unit) { detectTapGestures {} }) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("×", Modifier.clickable(onClick = onClose).padding(horizontal = 8.dp).semantics { contentDescription = "Close" }, color = colors.text, fontSize = 22.sp)
            }
            content()
        }
    }
}
