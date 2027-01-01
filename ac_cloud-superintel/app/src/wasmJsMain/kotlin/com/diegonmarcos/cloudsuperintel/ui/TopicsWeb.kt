package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.FeedBackend
import com.diegonmarcos.cloudsuperintel.FeedItemsCodec
import com.diegonmarcos.cloudsuperintel.FeedStore
import com.diegonmarcos.cloudsuperintel.TopicsCache
import com.diegonmarcos.cloudsuperintel.TopicsDecl
import com.diegonmarcos.cloudsuperintel.TopicsModel
import com.diegonmarcos.cloudsuperintel.WebBaked
import com.diegonmarcos.cloudsuperintel.bakedSectionsB64
import com.diegonmarcos.cloudsuperintel.postToUi
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KvStore
import com.diegonmarcos.fleet.platform.PickedFile
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.chat.C3BotFeedClient
import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.chat.json.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.launch

/** [FeedStore] over the browser's store: the read marks, the cursor and the items a reload starts from. */
private class WebFeedStore(private val kv: KvStore) : FeedStore {
    private fun marks(): JSONObject = runCatching { JSONObject(kv.getString("reads").orEmpty()) }.getOrDefault(JSONObject())
    override fun reads(): Map<String, Long> = marks().let { r -> r.keys().asSequence().associateWith { r.getLong(it) } }
    override fun setRead(channelId: String, n: Long) = kv.putString("reads", marks().put(channelId, n).toString())
    override var baselined: Boolean
        get() = kv.getBoolean("baselined", false)
        set(v) = kv.putBoolean("baselined", v)
    override var cursor: Long
        get() = kv.getLong("cursor", 0L)
        set(v) = kv.putLong("cursor", v)
    override fun items(): List<FeedItem> = FeedItemsCodec.decode(kv.getString("items"))
    // a history too big for the browser's quota is read again from the server
    override fun saveItems(items: List<FeedItem>) {
        runCatching { kv.putString("items", FeedItemsCodec.encode(items)) }.onFailure { kv.remove("items") }
    }
}

private class WebTopicsCache(private val kv: KvStore, private val key: String) : TopicsCache {
    override fun read(): String? = kv.getString(key)
    override fun write(json: String) {
        runCatching { kv.putString(key, json) }
    }
}

/**
 * Topics in a browser: the direct C3 Bot feed through its public addresses, signed with the bearer the person gave this page, over the
 * same [FeedBackend], [TopicsModel] and [TopicsScreen] as the APK. Cloud Chat, notifications and end-to-end keys stay on the phone.
 */
@OptIn(ExperimentalEncodingApi::class)
@Composable
internal fun WebTopics(modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val bearer = AiWeb.bearer()
    val model = remember(bearer) {
        val decl = TopicsDecl.fromSections(Base64.Default.decode(bakedSectionsB64).decodeToString())
        val kv = FleetPlatform.current.kv("si-topics")
        val why = { AiWeb.bearer() to if (AiWeb.bearer().isEmpty()) WebBaked.notice("topics") else "" }
        val feed = FeedBackend(C3BotFeedClient(WebBaked.feedBases) { AiWeb.bearer() }, decl, WebFeedStore(kv), why)
        TopicsModel(feed, decl, scope, cache = WebTopicsCache(kv, "snapshot"), outboxStore = WebTopicsCache(kv, "outbox"))
    }
    DisposableEffect(model) {
        model.start()
        onDispose { model.stop() }
    }
    // the feed words a missing bearer for the phone; a page is given it in the row above
    fun here(line: String) = if (line == FeedBackend.NOT_DELIVERED) WebBaked.notice("topics") else line
    val data = model.data.copy(note = here(model.data.note), sourceNotes = model.data.sourceNotes.mapValues { here(it.value) })
    TopicsScreen(
        data, onSend = { c, t -> model.send(c, t) }, onOpen = model::opened, onVote = model::vote, modifier = modifier.fillMaxSize(),
        onReply = { c, t, r -> model.send(c, t, r) }, onReact = model::react,
        onAttach = { c -> scope.launch { FleetPlatform.current.files.pick()?.let { f -> model.attach(c, f.name, f.bytes) {} } } },
        onLoadOlder = model::loadOlder, onRetry = model::flushOutbox, onDiscard = model::discard,
        onFileBytes = { f, done -> model.download(f) { bytes -> postToUi { done(bytes) } } },
        onOpenFile = { f -> model.download(f) { bytes -> if (bytes != null) scope.launch { FleetPlatform.current.files.export(PickedFile(f.name, f.mime, bytes)) } } },
        onEdit = { id, t -> model.edit(id, t) {} },
        onDelete = { id -> model.delete(id) {} },
        onForward = model::forward,
        onServerSearch = { q, done -> model.searchServer(q) { hits -> postToUi { done(hits) } } },
    )
}
