package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.C3BotFeedApi
import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.chat.FeedFile
import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.chat.FeedPage
import com.diegonmarcos.superapp.chat.FeedPoll

/** #2092 A fake relay feed (what c3-public-api serves) and the in-memory pieces the feed backend needs. */
class FakeFeed : C3BotFeedApi {
    val items = mutableListOf<FeedItem>()
    var head = 0L
    @Volatile var down: FeedException? = null
    val sent = mutableListOf<Triple<String, String?, String?>>()   // text, topic, replyTo
    val sentFiles = mutableListOf<List<Any?>>()   // name, mime, bytes, caption, topic, replyTo
    val answers = mutableListOf<Pair<String, List<Int>>>()
    val reacts = mutableListOf<Triple<String, String, Boolean>>()
    var refuse = false
    var files = mapOf<String, ByteArray>()

    fun add(i: FeedItem): FeedItem { head++; val n = i.copy(seq = head); items.removeAll { it.id == n.id }; items += n; return n }
    fun text(id: String, text: String, topic: String? = null, atMs: Long = 100L + head, from: String = "c3-bot") =
        add(FeedItem(0, id, atMs, 1, "text", if (topic == null) "dm" else "group", "-100", null, topic, topic, from, text))
    fun poll(id: String, topic: String, chosen: List<Int> = emptyList(), multiple: Boolean = false) =
        add(FeedItem(0, id, 100L + head, 1, "poll", "group", "-100", 27, topic, topic, "c3-bot", "Deploy?", poll = FeedPoll(id, null, "Deploy?", listOf("Approve", "Deny", "Later"), multiple, chosen)))

    val reads = java.util.concurrent.CopyOnWriteArrayList<Long>()
    override fun read(after: Long, waitS: Int, limit: Int): FeedPage {
        reads += after
        down?.let { throw it }
        val got = items.filter { it.seq > after }.sortedBy { it.seq }.take(limit)
        if (got.isEmpty() && waitS > 0) Thread.sleep(40)   // a long-poll with nothing new waits
        return FeedPage(got, got.lastOrNull()?.seq ?: after, head)
    }
    override fun answer(pollId: String, optionIds: List<Int>) { if (refuse) throw FeedException(500, "x"); answers += pollId to optionIds }
    override fun send(text: String, topic: String?, replyTo: String?, id: String): String { if (refuse) throw FeedException(500, "x"); sent += Triple(text, topic, replyTo); return id }
    override fun sendFile(name: String, mime: String, bytes: ByteArray, caption: String, topic: String?, replyTo: String?, id: String): String {
        if (refuse) throw FeedException(500, "x"); sentFiles += listOf(name, mime, bytes.size, caption, topic, replyTo); return id
    }
    override fun file(id: String): ByteArray = files[id] ?: throw FeedException(404, "no file")
    override fun react(id: String, emoji: String, on: Boolean) { if (refuse) throw FeedException(500, "x"); reacts += Triple(id, emoji, on) }

    /** #2103 P3/P4/P8 the server halves, as the relay answers them. [serverOnly] are items the relay holds that [read] never returned to the phone. */
    val serverOnly = mutableListOf<FeedItem>()
    val olderCalls = java.util.concurrent.CopyOnWriteArrayList<Long>()
    val marks = java.util.concurrent.CopyOnWriteArrayList<Triple<String?, Int?, Long>>()
    var searchCalls = 0
    override fun older(before: Long, limit: Int): FeedPage {
        olderCalls += before
        down?.let { throw it }
        val all = (items + serverOnly).filter { it.seq < before }.sortedBy { it.seq }
        val got = all.takeLast(limit)
        return FeedPage(got, got.firstOrNull()?.seq ?: before, head)
    }
    override fun search(q: String, limit: Int): List<FeedItem> {
        searchCalls++
        return (items + serverOnly).filter { it.text.contains(q, ignoreCase = true) }.sortedByDescending { it.seq }.take(limit)
    }
    override fun markRead(chatId: String?, threadId: Int?, seq: Long) { marks += Triple(chatId, threadId, seq) }

    /** #2103 P6 the relay's edit and delete: the author only (the owner's items), versions kept, a tombstone on delete; a new seq each. */
    val edits = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    val deletes = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun edit(id: String, text: String) {
        if (refuse) throw FeedException(500, "x")
        val i = items.firstOrNull { it.id == id } ?: throw FeedException(404, "no such item")
        if (i.from != FeedItem.ME && i.kind != "owner") throw FeedException(403, "only the author")
        edits += id to text
        add(i.copy(text = text, rev = i.rev + 1, editedAtMs = 999L, versions = i.versions + com.diegonmarcos.superapp.chat.FeedVersion(i.rev, i.atMs, i.text)))
    }
    override fun delete(id: String) {
        if (refuse) throw FeedException(500, "x")
        val i = items.firstOrNull { it.id == id } ?: throw FeedException(404, "no such item")
        if (i.from != FeedItem.ME && i.kind != "owner") throw FeedException(403, "only the author")
        deletes += id
        add(i.copy(text = "", rev = i.rev + 1, deleted = true, deletedAtMs = 999L, deletedBy = FeedItem.ME, versions = i.versions + com.diegonmarcos.superapp.chat.FeedVersion(i.rev, i.atMs, i.text)))
    }
}

class MemStore : FeedStore {
    val map = mutableMapOf<String, Long>()
    override fun reads(): Map<String, Long> = map
    override fun setRead(channelId: String, n: Long) { map[channelId] = n }
    override var baselined: Boolean = false
    /** #2103 the durable copy, through the real codec (what a restart reads back). */
    override var cursor: Long = 0L
    var itemsJson: String? = null
    override fun items(): List<FeedItem> = FeedItemsCodec.decode(itemsJson)
    override fun saveItems(items: List<FeedItem>) { itemsJson = FeedItemsCodec.encode(items) }
}

class MemCache(var json: String? = null) : TopicsCache {
    override fun read(): String? = json
    override fun write(json: String) { this.json = json }
}

fun fileItem(id: String, topic: String?, name: String = "details.md") =
    FeedItem(0, id, 100L, 1, "file", if (topic == null) "dm" else "group", "-100", null, topic, topic, "c3-bot", "details", file = FeedFile(name, 6, "text/markdown", "details"))
