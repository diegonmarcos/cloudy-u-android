package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** The feed, the chip and what is playing, kept while the reader is on another tab. */
@Stable
class MediaState {
    var decl by mutableStateOf<MediaDecl?>(null)
    var videos by mutableStateOf(emptyList<Video>())
    var errors by mutableStateOf(emptyList<Pair<String, String>>())
    var failure by mutableStateOf("")
    var loading by mutableStateOf(false)
    var chip by mutableStateOf("all")
    var playing by mutableStateOf("")
    var slot by mutableStateOf(MediaSlot(0, 0, 0, 0))
    var loadedWithKey = false

    private suspend fun load(host: MediaHost, offered: Boolean, force: Boolean) {
        val channels = if (offered) decl?.channels.orEmpty() else emptyList()
        loading = true
        loadedWithKey = host.hasKey()
        runCatching {
            val feed = loadMediaFeed(channels, { host.fetch(it, force) }, host::remembered, host::remember)
            videos = feed.videos
            errors = feed.errors
            failure = feedFailure(channels, feed)
            if (loadedWithKey) videos.map { it.id }.chunked(50).take(3).forEach { ids ->
                // a missing or refused key leaves the feed as the RSS gave it
                runCatching { videos = enrich(videos, parseStats(host.fetch(apiUrl(ids), force))) }
            }
        }.onFailure { failure = it.message ?: it.toString() }
        loading = false
    }

    suspend fun open(host: MediaHost, offered: Boolean) {
        if (decl == null) decl = parseMedia(host.config())
        if (!offered) {
            videos = emptyList()
            failure = ""
        } else if (!loading && (videos.isEmpty() || loadedWithKey != host.hasKey())) load(host, offered, false)
    }

    suspend fun refresh(host: MediaHost, offered: Boolean) {
        if (!loading && decl != null) load(host, offered, true)
    }
}

/** #2490 the Media tab: chips, large 16:9 cards, pull to refresh, and the official embed playing over the slot above the header. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaScreen(host: MediaHost, state: MediaState, dark: Boolean, images: Boolean, offered: Boolean, modifier: Modifier = Modifier) {
    val colors = remember(dark) { NewsColors(dark) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    LaunchedEffect(host, offered) { state.open(host, offered) }
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 12 } }
    LaunchedEffect(scrolled, state.playing) { if (state.playing.isNotEmpty()) host.playerMode(scrolled, state.slot) }

    val decl = state.decl
    val channels = decl?.channels.orEmpty()
    val chips = mediaChips(decl?.chips.orEmpty(), channels, state.videos)
    val chip = chips.firstOrNull { it.id == state.chip } ?: chips.firstOrNull()
    val shown = filterVideos(state.videos, chip, channels)
    val now = host.now()

    BoxWithConstraints(modifier.fillMaxSize().background(colors.page)) {
        val width = maxWidth.value.toInt()
        val slot = MediaSlot(0, 0, width, width * 9 / 16)
        PullToRefreshBox(isRefreshing = state.loading && state.videos.isNotEmpty(), onRefresh = { scope.launch { state.refresh(host, offered) } }) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Column {
                        if (state.playing.isNotEmpty()) Box(Modifier.fillMaxWidth().height(slot.height.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(MediaText.TITLE, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                            Pill(MediaText.REFRESH, false, colors) { scope.launch { state.refresh(host, offered) } }
                        }
                        val problem = if (decl != null && channels.isEmpty()) MediaText.NO_CHANNEL + (decl.errors.firstOrNull()?.let { " ($it)" }.orEmpty()) else state.failure
                        if (problem.isNotEmpty()) Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(problem, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.errorBg).padding(12.dp), color = colors.errorText, fontSize = 13.sp)
                            Pill(MediaText.RETRY, false, colors) { scope.launch { state.refresh(host, offered) } }
                        } else if (state.errors.isNotEmpty() && state.videos.isNotEmpty()) {
                            val first = state.errors.first()
                            Text("${state.errors.size} of ${channels.size} channels could not be read (${first.first}: ${first.second}).", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), color = colors.textMuted, fontSize = 11.5.sp)
                        }
                        LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(chips) { c ->
                                Pill(c.label, c.id == chip?.id, colors) {
                                    state.chip = c.id
                                    scope.launch { list.scrollToItem(0) }
                                }
                            }
                        }
                    }
                }
                if (shown.isEmpty()) item {
                    val note = if (state.loading) MediaText.LOADING else if (state.failure.isEmpty()) MediaText.EMPTY else ""
                    Text(note, Modifier.fillMaxWidth().padding(vertical = 24.dp), color = colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
                items(shown, key = { it.id }) { v ->
                    VideoCard(v, channels.firstOrNull { it.id == v.channelKey }, images, now, colors, host) {
                        state.slot = slot
                        scope.launch {
                            list.scrollToItem(0)
                            if (host.play(embedUrl(v.id, host.resumeSec(v.id)), slot)) state.playing = v.id
                            else host.openExternal("https://www.youtube.com/watch?v=${v.id}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(label: String, active: Boolean, colors: NewsColors, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(50)).background(if (active) colors.fill else colors.surfaceStrong).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        color = if (active) colors.fillText else colors.textSecondary, fontSize = 12.5.sp,
    )
}

/** The large thumbnail, falling back to the high-quality one when maxres is missing or a 120px grey stub. */
@Composable
private fun BoxScope.VideoPicture(v: Video, images: Boolean, colors: NewsColors, host: NewsHost) {
    val picture by produceState<ImageBitmap?>(null, v.id, images) {
        value = if (!images) null else runCatching { host.image(thumbMax(v.id), 400) }.getOrNull()?.takeIf { it.width > 120 }
            ?: runCatching { host.image(secureImageUrl(v.thumb), 400) }.getOrNull()
    }
    val bitmap = picture
    if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Canvas(Modifier.size(48.dp).align(Alignment.Center)) {
        drawPath(Path().apply { moveTo(size.width * 0.33f, size.height * 0.2f); lineTo(size.width * 0.8f, size.height * 0.5f); lineTo(size.width * 0.33f, size.height * 0.8f); close() }, colors.iconFaint)
    }
}

@Composable
private fun VideoCard(v: Video, channel: MediaChannel?, images: Boolean, now: Long, colors: NewsColors, host: NewsHost, onPlay: () -> Unit) {
    val name = v.channelName.ifEmpty { channel?.label.orEmpty() }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = v.title, onClick = onPlay)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.surfaceStrong)) {
            VideoPicture(v, images, colors, host)
            val badge = if (v.isLive) MediaText.LIVE else formatDuration(v.durationSec)
            if (badge.isNotEmpty()) Text(
                badge,
                Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(if (v.isLive) Color(0xFFC4302B) else Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(name, channel?.avatar.orEmpty(), images, host)
            Column {
                Text(v.title, color = colors.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(name, formatViews(v.views), videoAge(v.published, now)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 3.dp), color = colors.textMuted, fontSize = 12.5.sp)
            }
        }
    }
}

/** The declared channel picture, else a letter disc in a hue of the name. */
@Composable
private fun Avatar(name: String, avatar: String, images: Boolean, host: NewsHost) {
    val picture by produceState<ImageBitmap?>(null, avatar, images) {
        value = if (images && avatar.isNotEmpty()) runCatching { host.image(secureImageUrl(avatar)) }.getOrNull() else null
    }
    val hue = (domainHash(name) % 360u).toFloat()
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.hsl(hue, 0.45f, 0.32f)), contentAlignment = Alignment.Center) {
        val bitmap = picture
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text((name.trim().take(1).ifEmpty { "?" }).uppercase(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
