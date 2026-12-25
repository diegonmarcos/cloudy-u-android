package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.appstore.dl.DlText
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2407 THE HISTORY of the two queues: one feed of what finished in either (done, failed, stopped), newest first. A queue entry is
 * copied here when it finishes, with every field its expanded row had, so it outlives the engine record, the board row and the next
 * pass of the auto queue. Pure Kotlin: [StoreQueueControl] persists the [Book] beside the queue, StoreQueuePage draws it.
 */
object StoreHistory {

    enum class Result(val title: String) { DONE("Done"), FAILED("Failed"), STOPPED("Stopped") }

    /** One finished entry. [durationMs] -1 = its start was never seen. [fields] = the queue row's fields as they were at the end. */
    data class Record(
        val queue: StoreQueue.Q, val key: String, val label: String, val appId: String, val version: String, val chip: String,
        val result: Result, val finishedAt: Long, val durationMs: Long, val bytes: Long, val total: Long, val error: String,
        val fields: List<Pair<String, String>>,
    ) {
        val id get() = "${queue.mark}:$key:$finishedAt"
        val queueWord get() = if (queue == StoreQueue.Q.DOWNLOAD) "Download" else "Install"
        val canRetry get() = result != Result.DONE
        fun sizeText() = if (bytes <= 0 && total <= 0) "size unknown" else DlText.size(if (total > 0) total else bytes)
        fun durationText(): String {
            val s = durationMs / 1000
            return when {
                durationMs < 0 -> "unknown"
                s < 60 -> "${s}s"
                s < 3600 -> "${s / 60} min ${s % 60}s"
                else -> "${s / 3600} h ${(s % 3600) / 60} min"
            }
        }
    }

    /** What was last recorded for a "D:pkg" / "I:pkg", so one finish is one record. */
    data class Mark(val result: Result, val addedAt: Long)

    data class Book(
        val records: List<Record> = emptyList(),
        val marks: Map<String, Mark> = emptyMap(),
        /** When a pending entry was first seen: its duration counts from here. */
        val since: Map<String, Long> = emptyMap(),
    ) {
        /** The entry runs again (Restart, Retry): its next finish is a new record. */
        fun again(q: StoreQueue.Q, key: String) = copy(marks = marks - "${q.mark}:$key")
        /** Clear history: the records go; the marks stay, so nothing already cleared comes back. */
        fun cleared() = copy(records = emptyList())
    }

    /** Folds the queues as they are [now] into [book], keeping at most [cap] records (the oldest dropped first). */
    fun observe(
        book: Book, entries: List<StoreQueue.Entry>, now: Long, cap: Int, addedAt: Map<String, Long> = emptyMap(),
        extra: (StoreQueue.Entry) -> List<Pair<String, String>> = { emptyList() },
    ): Book {
        var records = book.records
        val marks = HashMap(book.marks)
        val since = HashMap(book.since)
        for (e in entries) {
            val k = "${e.queue.mark}:${e.key}"
            val at = if (e.queue == StoreQueue.Q.DOWNLOAD) addedAt[e.key] ?: 0L else 0L
            if (e.pending) {
                marks.remove(k)
                since.getOrPut(k) { if (at in 1..now) at else now }
                continue
            }
            val result = if (e.removed) Result.STOPPED else if (e.group == StoreQueue.Group.FAILED) Result.FAILED else Result.DONE
            val m = marks[k]
            if (m != null && m.result == result && (m.addedAt == at || m.addedAt == 0L || at == 0L)) {
                if (at != 0L) marks[k] = m.copy(addedAt = at)
                continue
            }
            marks[k] = Mark(result, at)
            val start = since.remove(k)
            records = listOf(Record(e.queue, e.key, e.label, e.appId, e.version, e.chipText(), result, now,
                if (start != null) now - start else -1L, e.item.bytes, e.item.total, e.item.reason,
                StoreQueue.fields(e) + extra(e))) + records
        }
        return Book(records.take(cap), marks, since)
    }

    /** Newest first; [result] / [queue] null = all. */
    fun view(records: List<Record>, result: Result?, queue: StoreQueue.Q?): List<Record> =
        records.filter { (result == null || it.result == result) && (queue == null || it.queue == queue) }.sortedByDescending { it.finishedAt }

    /** The tab's count: failures since the last Clear. */
    fun failed(records: List<Record>) = records.count { it.result == Result.FAILED }

    fun toJson(b: Book): JSONObject = JSONObject()
        .put("records", JSONArray(b.records.map { r ->
            JSONObject().put("q", r.queue.mark).put("key", r.key).put("label", r.label).put("appId", r.appId).put("version", r.version)
                .put("chip", r.chip).put("result", r.result.name).put("finishedAt", r.finishedAt).put("durationMs", r.durationMs)
                .put("bytes", r.bytes).put("total", r.total).put("error", r.error)
                .put("fields", JSONArray(r.fields.map { JSONArray().put(it.first).put(it.second) }))
        }))
        .put("marks", JSONObject().also { o -> b.marks.forEach { (k, m) -> o.put(k, JSONObject().put("result", m.result.name).put("addedAt", m.addedAt)) } })
        .put("since", JSONObject().also { o -> b.since.forEach { (k, v) -> o.put(k, v) } })

    fun fromJson(o: JSONObject?): Book {
        if (o == null) return Book()
        val a = o.optJSONArray("records")
        val marks = o.optJSONObject("marks") ?: JSONObject()
        val since = o.optJSONObject("since") ?: JSONObject()
        return Book(
            List(a?.length() ?: 0) { n ->
                val r = a!!.getJSONObject(n)
                val f = r.optJSONArray("fields")
                Record(if (r.optString("q") == StoreQueue.Q.INSTALL.mark) StoreQueue.Q.INSTALL else StoreQueue.Q.DOWNLOAD,
                    r.getString("key"), r.optString("label"), r.optString("appId"), r.optString("version"), r.optString("chip"),
                    Result.valueOf(r.getString("result")), r.optLong("finishedAt"), r.optLong("durationMs", -1L),
                    r.optLong("bytes"), r.optLong("total", -1L), r.optString("error"),
                    List(f?.length() ?: 0) { i -> f!!.getJSONArray(i).let { it.getString(0) to it.getString(1) } })
            },
            marks.keys().asSequence().associateWith { k -> marks.getJSONObject(k).let { Mark(Result.valueOf(it.getString("result")), it.optLong("addedAt")) } },
            since.keys().asSequence().associateWith { since.getLong(it) },
        )
    }
}
