package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.appstore.dl.DlJob
import com.diegonmarcos.superapp.appstore.dl.DlState
import com.diegonmarcos.superapp.appstore.dl.DlText
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2337 THE TWO QUEUES of Cloud Store: Download and Install, built from the same state the Activity panel and the background card read
 * (the engine's records, the [JobBoard] rows, the persisted auto queue) plus what the user asked of the queues ([Control]). Pure
 * Kotlin, no android: StoreQueuePage draws what this says, [StoreQueueControl] acts, and a JVM test pins the split and the numbers.
 */
object StoreQueue {

    enum class Q(val title: String, val mark: String) { DOWNLOAD("Download queue", "D"), INSTALL("Install queue", "I") }

    /** The list's groups, in order. */
    enum class Group(val title: String) { RUNNING("Running"), QUEUED("Queued"), PAUSED("Paused"), FAILED("Failed"), DONE("Done") }

    // the chips that are more than a group
    const val VERIFYING = "verifying"
    const val INSTALLING = "installing"
    const val WAITING_USER = "waiting for you"
    const val DONE_WAITING_INSTALL = "done · waiting install"
    const val REMOVED = "removed"

    /** A record the user stopped: it stays listed (Restart all brings it back) until Clear. [build] = the build it was for. */
    data class Removed(val queue: Q, val key: String, val label: String, val build: String = "")

    /** What the user asked of the queues. Persisted (it survives a restart and a reboot); every change is a new value. */
    data class Control(
        val downloadPaused: Boolean = false,
        val installPaused: Boolean = false,
        val pausedDownload: Set<String> = emptySet(),
        val pausedInstall: Set<String> = emptySet(),
        val removed: List<Removed> = emptyList(),
        /** "D:pkg" / "I:pkg": finished records Clear dropped from that queue's list. */
        val cleared: Set<String> = emptySet(),
        /** Move to top: the first entry here is next. */
        val top: List<String> = emptyList(),
        /** Apps an install was asked for (they belong to the install queue while their download runs). */
        val intents: Set<String> = emptySet(),
    ) {
        fun paused(q: Q) = if (q == Q.DOWNLOAD) downloadPaused else installPaused
        fun removedIn(q: Q, key: String) = removed.any { it.queue == q && it.key == key }
        /** Nothing may START for [key] in the download queue. */
        fun downloadHeld(key: String) = downloadPaused || key in pausedDownload || removedIn(Q.DOWNLOAD, key)
        fun installHeld(key: String) = installPaused || key in pausedInstall || removedIn(Q.INSTALL, key) || removedIn(Q.DOWNLOAD, key)
        fun rank(key: String): Int = top.indexOf(key).let { if (it < 0) Int.MAX_VALUE else it }

        fun pauseQueue(q: Q) = if (q == Q.DOWNLOAD) copy(downloadPaused = true) else copy(installPaused = true)
        /** Resume all: the queue and every entry paused in it. */
        fun resumeQueue(q: Q) = if (q == Q.DOWNLOAD) copy(downloadPaused = false, pausedDownload = emptySet())
            else copy(installPaused = false, pausedInstall = emptySet())
        fun pause(q: Q, key: String) = if (q == Q.DOWNLOAD) copy(pausedDownload = pausedDownload + key) else copy(pausedInstall = pausedInstall + key)
        fun resume(q: Q, key: String) = if (q == Q.DOWNLOAD) copy(pausedDownload = pausedDownload - key) else copy(pausedInstall = pausedInstall - key)
        fun remove(r: Removed) = resume(r.queue, r.key).copy(removed = removed.filterNot { it.queue == r.queue && it.key == r.key } + r,
            cleared = cleared - "${r.queue.mark}:${r.key}", top = top - r.key)
        /** An explicit ask for these apps (a tap, a batch button, Restart): their stop, per-entry pause and clear are forgotten. */
        fun ask(keys: Collection<String>): Control {
            val k = keys.toSet()
            return copy(removed = removed.filterNot { it.key in k }, pausedDownload = pausedDownload - k, pausedInstall = pausedInstall - k,
                cleared = cleared - k.flatMap { listOf("D:$it", "I:$it") }.toSet())
        }
        fun moveToTop(key: String) = copy(top = listOf(key) + (top - key))
        fun intend(key: String) = if (key in intents) this else copy(intents = intents + key)
        /** The install landed: nothing is asked of it any more. */
        fun landed(key: String) = copy(intents = intents - key, top = top - key)
        /** Clear: drop [keys] (finished records of [q]) from the list. */
        fun clear(q: Q, keys: Collection<String>): Control {
            val k = keys.toSet()
            return copy(removed = removed.filterNot { it.queue == q && it.key in k }, cleared = cleared + k.map { "${q.mark}:$it" },
                intents = if (q == Q.INSTALL) intents - k else intents)
        }

        fun toJson(): JSONObject = JSONObject().put("downloadPaused", downloadPaused).put("installPaused", installPaused)
            .put("pausedDownload", JSONArray(pausedDownload.toList())).put("pausedInstall", JSONArray(pausedInstall.toList()))
            .put("removed", JSONArray(removed.map { JSONObject().put("q", it.queue.mark).put("key", it.key).put("label", it.label).put("build", it.build) }))
            .put("cleared", JSONArray(cleared.toList())).put("top", JSONArray(top)).put("intents", JSONArray(intents.toList()))

        companion object {
            private fun JSONObject.strings(k: String): List<String> = optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()

            fun fromJson(o: JSONObject?): Control {
                if (o == null) return Control()
                val rm = o.optJSONArray("removed")
                return Control(
                    o.optBoolean("downloadPaused"), o.optBoolean("installPaused"),
                    o.strings("pausedDownload").toSet(), o.strings("pausedInstall").toSet(),
                    List(rm?.length() ?: 0) { n ->
                        val r = rm!!.getJSONObject(n)
                        Removed(if (r.optString("q") == Q.INSTALL.mark) Q.INSTALL else Q.DOWNLOAD, r.getString("key"), r.optString("label"), r.optString("build"))
                    },
                    o.strings("cleared").toSet(), o.strings("top"), o.strings("intents").toSet(),
                )
            }
        }
    }

    /** One app of the persisted auto queue, as the queues read it. */
    data class Auto(
        val key: String, val appId: String, val label: String, val status: String, val failedAt: String = "",
        val bytes: Long = 0, val version: String = "", val source: String = "",
        val attempts: Int = 0, val retryMax: Int = 0, val nextText: String = "", val reason: String = "",
    )

    /** #2432 An APK on disk, downloaded and verified, newer than what is installed: ALWAYS an Install-queue entry. [waiting] = handed
     *  to Android's installer, no verdict yet; [error] = why its last install did not finish. */
    data class Staged(
        val key: String, val label: String, val appId: String = "", val version: String = "", val bytes: Long = 0,
        val file: String = "", val source: String = "", val waiting: Boolean = false, val error: String = "",
    )

    /** One entry of one queue. [item] carries the same fields the Activity list shows. */
    data class Entry(
        val queue: Q, val key: String, val label: String, val group: Group, val chip: String,
        val item: StoreActivity.Item,
        val position: Int = 0, val version: String = "", val source: String = "", val appId: String = "",
        val file: String = "", val cached: Boolean = false,
    ) {
        val removed get() = chip == REMOVED
        val pending get() = group == Group.RUNNING || group == Group.QUEUED || group == Group.PAUSED
        /** The collapsed row's state chip. */
        fun chipText(): String = when {
            group == Group.QUEUED && chip == "queued" && position > 0 -> "queued #$position"
            chip == "downloading" && item.percent >= 0 -> "downloading ${item.percent}%"
            else -> chip
        }
    }

    class Model(val download: List<Entry>, val install: List<Entry>) {
        fun of(q: Q) = if (q == Q.DOWNLOAD) download else install
    }

    private fun downloadSide(j: DlJob?, r: JobBoard.Row?, a: Auto?, c: Control, key: String, staged: Boolean): Pair<Group, String>? {
        val installStage = r != null && (r.phase == JobBoard.Phase.INSTALLING || (r.phase == JobBoard.Phase.QUEUED && r.waitingFor == "install"))
        val base: Pair<Group, String>? = when {
            c.removedIn(Q.DOWNLOAD, key) -> return Group.DONE to REMOVED
            j != null && j.state != DlState.CANCELLED -> when (j.state) {
                DlState.RUNNING -> Group.RUNNING to "downloading"
                DlState.VERIFYING -> Group.RUNNING to VERIFYING
                DlState.PAUSED -> Group.PAUSED to "paused"
                DlState.FAILED -> Group.FAILED to "failed"
                DlState.DONE -> Group.DONE to "done"
                else -> Group.QUEUED to "queued"
            }
            r != null && r.phase == JobBoard.Phase.DOWNLOADING -> Group.RUNNING to "downloading"
            r != null && r.phase == JobBoard.Phase.VERIFYING && !staged && !r.installed && a?.status != StoreAuto.INSTALLING -> Group.RUNNING to VERIFYING
            r != null && r.phase == JobBoard.Phase.PAUSED && r.waitingFor != "install" -> Group.PAUSED to "paused"
            r != null && r.phase == JobBoard.Phase.QUEUED && r.waitingFor != "install" -> Group.QUEUED to "queued"
            r != null && r.phase == JobBoard.Phase.FAILED && !r.installed && a?.failedAt != StoreStages.INSTALL -> Group.FAILED to "failed"
            a != null && a.status == StoreAuto.FAILED && a.failedAt != StoreStages.INSTALL -> Group.FAILED to "failed"
            a != null && (a.status == StoreAuto.QUEUED || a.status == StoreAuto.DOWNLOADING) && !installStage && !staged -> Group.QUEUED to "queued"
            a != null && a.status != StoreAuto.HANDED -> Group.DONE to "done"
            installStage -> Group.DONE to "done"
            r != null && r.phase == JobBoard.Phase.DONE && !r.installed -> Group.DONE to "done"
            else -> null
        }
        if (base != null && base.first == Group.QUEUED && (c.downloadPaused || key in c.pausedDownload)) return Group.PAUSED to "paused"
        return base
    }

    /** #2432 The Install queue: only what is downloaded and verified ([st] on disk, or a state only a downloaded app can have). */
    private fun installSide(j: DlJob?, r: JobBoard.Row?, a: Auto?, c: Control, key: String, dl: Pair<Group, String>?, st: Staged?): Pair<Group, String>? {
        val asked = st != null || a != null || key in c.intents || c.removedIn(Q.INSTALL, key) || r != null && (r.staged || r.installed ||
            r.phase == JobBoard.Phase.INSTALLING || r.waitingFor == "install")
        if (!asked || a?.status == StoreAuto.HANDED) return null
        if (c.removedIn(Q.INSTALL, key)) return Group.DONE to REMOVED
        // a download the user stopped, or one that failed with nothing on disk, is that queue's record: nothing to install
        if (dl != null && (dl.second == REMOVED || st == null && dl.first == Group.FAILED)) return null
        // still downloading (queued, running, paused): it is the Download queue's, not this one's
        if (dl != null && (dl.first == Group.RUNNING || dl.first == Group.QUEUED || dl.first == Group.PAUSED)) return null
        val verifiedInstall = r?.phase == JobBoard.Phase.VERIFYING && (j == null || j.state == DlState.DONE)
        val live = when {
            r?.phase == JobBoard.Phase.INSTALLING -> Group.RUNNING to INSTALLING
            verifiedInstall -> Group.RUNNING to VERIFYING
            st?.waiting == true -> Group.QUEUED to WAITING_USER
            st == null && (r != null && r.phase == JobBoard.Phase.DONE && r.installed || a?.status == StoreAuto.INSTALLED) -> Group.DONE to "done"
            a?.status == StoreAuto.PENDING -> Group.QUEUED to WAITING_USER
            a != null && (a.status == StoreAuto.FAILED || a.status == StoreAuto.HELD) && a.failedAt == StoreStages.INSTALL -> Group.FAILED to "failed"
            r != null && r.phase == JobBoard.Phase.FAILED -> Group.FAILED to "failed"
            st != null && st.error.isNotEmpty() && (r == null || r.finished) && a?.status != StoreAuto.RETRY -> Group.FAILED to "failed"
            a?.status == StoreAuto.INSTALLING && r == null -> Group.RUNNING to INSTALLING
            else -> null
        }
        if (live != null) return live
        val downloaded = st != null || a?.status == StoreAuto.DOWNLOADED || a?.status == StoreAuto.INSTALLING || a?.status == StoreAuto.RETRY ||
            r != null && (r.waitingFor == "install" || r.installed)
        if (!downloaded) return null
        if (c.installPaused || key in c.pausedInstall || r?.phase == JobBoard.Phase.PAUSED && r.waitingFor == "install") return Group.PAUSED to "paused"
        if (a?.status == StoreAuto.RETRY) return Group.QUEUED to "retry"
        return Group.QUEUED to "queued"
    }

    private fun phaseOf(g: Group, chip: String): StoreActivity.Phase = when (g) {
        Group.RUNNING -> when (chip) { VERIFYING -> StoreActivity.Phase.VERIFYING; INSTALLING -> StoreActivity.Phase.INSTALLING; else -> StoreActivity.Phase.DOWNLOADING }
        Group.QUEUED -> when (chip) { "retry" -> StoreActivity.Phase.RETRY; WAITING_USER -> StoreActivity.Phase.WAITING_CONFIRM; else -> StoreActivity.Phase.QUEUED }
        Group.PAUSED -> StoreActivity.Phase.PAUSED
        Group.FAILED -> StoreActivity.Phase.FAILED
        Group.DONE -> if (chip == REMOVED) StoreActivity.Phase.FAILED else StoreActivity.Phase.DONE
    }

    fun build(jobs: List<DlJob>, rows: List<JobBoard.Row>, auto: List<Auto>, c: Control, staged: List<Staged> = emptyList()): Model {
        val live = jobs.filter { it.state != DlState.CANCELLED }.associateBy { it.pkg.ifEmpty { it.id } }
        val byRow = rows.associateBy { it.key }
        val byAuto = auto.associateBy { it.key }
        val byStaged = staged.associateBy { it.key }
        // queue order: the auto queue's, then the engine's (oldest first), then the board's; Move to top overrides.
        val keys = LinkedHashSet<String>()
        auto.forEach { keys += it.key }
        jobs.filter { it.state != DlState.CANCELLED }.sortedWith(compareByDescending<DlJob> { it.priority }.thenBy { it.addedAt }).forEach { keys += it.pkg.ifEmpty { it.id } }
        rows.forEach { keys += it.key }
        staged.forEach { keys += it.key }
        c.removed.forEach { keys += it.key }
        val ordered = keys.sortedBy { c.rank(it) }
        val items = StoreActivity.items(jobs, rows, auto.map { StoreActivity.QueueEntry(it.key, it.label, it.status, it.attempts, it.retryMax, it.nextText, it.reason) })
            .associateBy { it.key }
        val download = ArrayList<Entry>()
        val install = ArrayList<Entry>()
        for (k in ordered) {
            val j = live[k]; val r = byRow[k]; val a = byAuto[k]; val st = byStaged[k]
            val removedLabel = c.removed.firstOrNull { it.key == k }?.label
            val label = r?.label?.takeIf { it != k } ?: j?.label ?: a?.label ?: st?.label ?: removedLabel ?: r?.label ?: k
            val dl = downloadSide(j, r, a, c, k, st != null)
            val ins = installSide(j, r, a, c, k, dl, st)
            val base = items[k] ?: StoreActivity.Item(k, label, k, StoreActivity.Phase.QUEUED)
            fun entry(q: Q, s: Pair<Group, String>): Entry? {
                if ((s.first == Group.DONE || s.first == Group.FAILED) && "${q.mark}:$k" in c.cleared) return null
                var item = base.copy(label = label, phase = phaseOf(s.first, s.second))
                if (j != null) item = item.copy(engineId = j.id, engineState = j.state, bytes = j.bytes, total = j.total, retries = if (a != null && q == Q.INSTALL) a.attempts else j.failures)
                else if (a != null && item.total <= 0 && a.bytes > 0) item = item.copy(total = a.bytes)
                if (a != null && q == Q.INSTALL) item = item.copy(retries = a.attempts, retryMax = a.retryMax, nextText = a.nextText, reason = a.reason.ifEmpty { item.reason })
                if (st != null && q == Q.INSTALL) {
                    if (item.bytes <= 0) item = item.copy(bytes = st.bytes, total = st.bytes)
                    if (s.first == Group.FAILED && item.reason.isEmpty()) item = item.copy(reason = st.error)
                }
                if (s.second == REMOVED) item = item.copy(reason = "")
                val chip = if (q == Q.DOWNLOAD && s.second == "done" && ins != null && ins.first != Group.DONE) DONE_WAITING_INSTALL else s.second
                return Entry(q, k, label, s.first, chip, item,
                    version = a?.version?.takeIf { it.isNotEmpty() } ?: j?.versionCode?.takeIf { it > 0 }?.let { "v$it" } ?: st?.version.orEmpty(),
                    source = if (j == null && a == null && st != null && st.source.isNotEmpty()) st.source else sourceOf(j, a),
                    appId = a?.appId ?: j?.id ?: st?.appId.orEmpty(), file = j?.file?.takeIf { it.isNotEmpty() } ?: st?.file.orEmpty(),
                    cached = st != null || j?.state == DlState.DONE || a?.status == StoreAuto.DOWNLOADED || r?.waitingFor == "install")
            }
            dl?.let { entry(Q.DOWNLOAD, it) }?.let { download += it }
            ins?.let { entry(Q.INSTALL, it) }?.let { install += it }
        }
        return Model(number(download), number(install))
    }

    /** "#n" within the Queued group, in queue order. */
    private fun number(list: List<Entry>): List<Entry> {
        var n = 0
        return list.map { if (it.group == Group.QUEUED) it.copy(position = ++n) else it }
    }

    private fun sourceOf(j: DlJob?, a: Auto?): String {
        val from = j?.mirrorName?.takeIf { it.isNotEmpty() } ?: a?.source.orEmpty()
        val kind = when {
            a != null || j != null && j.namePrefix.startsWith("fleet-") -> "fleet release"
            else -> "external / F-Droid"
        }
        return if (from.isEmpty()) kind else "$kind · $from"
    }

    /** Every field an expanded row shows under its icons, in order. */
    fun fields(e: Entry): List<Pair<String, String>> {
        val i = e.item
        val out = ArrayList<Pair<String, String>>()
        out += "Phase" to (if (e.removed) REMOVED else i.phaseText())
        out += "Percent" to (if (i.percent >= 0) "${i.percent}%" else "unknown")
        out += "Bytes" to (DlText.size(i.bytes) + " of " + (if (i.total > 0) DlText.size(i.total) else "unknown"))
        if (i.bytesPerSec > 0) out += "Speed" to DlText.size(i.bytesPerSec) + "/s"
        if (i.etaSec >= 0) out += "ETA" to DlText.eta(i.etaSec)
        out += "Queue position" to (if (e.position > 0) "#${e.position}" else "not queued")
        out += "Last error" to i.reason.ifEmpty { "none" }
        out += "Retry count" to (if (i.retryMax > 0) "${i.retries}/${i.retryMax}" else "${i.retries}") + (if (i.nextText.isNotEmpty()) " · next ${i.nextText}" else "")
        out += "Version" to e.version.ifEmpty { "unknown" }
        out += "Package" to e.key
        out += "Source" to e.source
        out += "Cache" to (if (e.cached) "cached" else if (e.group == Group.RUNNING && e.queue == Q.DOWNLOAD) "downloading" else "not cached")
        out += "File" to e.file.ifEmpty { "none yet" }
        return out
    }

    // ── the header card and the control bar ──────────────────────────────────

    /** The queue's live totals, one line per entry of the header card. */
    fun header(q: Q, list: List<Entry>): List<String> {
        fun g(g: Group) = list.count { it.group == g }
        fun chip(c: String) = list.count { it.chip == c }
        if (q == Q.DOWNLOAD) {
            val of = list.filter { !it.removed }
            val bytes = of.sumOf { it.item.bytes.coerceAtLeast(0) }
            val total = of.sumOf { maxOf(it.item.total, it.item.bytes).coerceAtLeast(0) }
            val speed = of.filter { it.group == Group.RUNNING }.sumOf { it.item.bytesPerSec.coerceAtLeast(0) }
            val left = of.filter { it.pending && it.group != Group.PAUSED && it.item.total > 0 }.sumOf { (it.item.total - it.item.bytes).coerceAtLeast(0) }
            return listOf(
                "${g(Group.RUNNING)} downloading · ${g(Group.QUEUED)} queued · ${g(Group.PAUSED)} paused · ${g(Group.FAILED)} failed · ${chip(DONE_WAITING_INSTALL)} done waiting install",
                "${DlText.size(bytes)} of ${DlText.size(total)} · ${DlText.size(speed)}/s · " + (if (speed > 0) "~" + DlText.eta(left / speed) else "no ETA"),
            )
        }
        val retrying = chip("retry")
        return listOf(
            "${g(Group.RUNNING)} installing · ${chip("queued")} queued · ${chip(WAITING_USER)} waiting for you",
            "${g(Group.PAUSED)} paused · ${g(Group.FAILED)} failed · ${list.count { it.group == Group.DONE && !it.removed }} done · $retrying retrying · ${list.sumOf { it.item.retries }} retries",
        )
    }

    data class Bar(val resume: Boolean, val canToggle: Boolean, val canStop: Boolean, val canRestart: Boolean, val canClear: Boolean) {
        val toggle get() = if (resume) "Resume all" else "Pause all"
    }

    /** Stop all's targets: every pending entry. */
    fun stoppable(list: List<Entry>) = list.filter { it.pending }
    /** Restart all's targets: every failed and stopped entry, in queue order. */
    fun restartable(list: List<Entry>) = list.filter { it.group == Group.FAILED || it.removed }
    /** Clear's targets: finished records (done, failed, removed). Never running work. */
    fun clearable(list: List<Entry>) = list.filter { it.group == Group.DONE || it.group == Group.FAILED }

    fun bar(q: Q, list: List<Entry>, c: Control): Bar {
        val moving = list.any { it.group == Group.RUNNING || it.group == Group.QUEUED }
        val resume = c.paused(q) || !moving && list.any { it.group == Group.PAUSED }
        return Bar(resume, resume || moving, stoppable(list).isNotEmpty(), restartable(list).isNotEmpty(), clearable(list).isNotEmpty())
    }

    /** #2407 What a queue tab lists: running, queued and paused. Finished entries are History's ([StoreHistory]). */
    fun active(list: List<Entry>) = list.filter { it.pending }
    /** The tab's count: what is still to be done. */
    fun count(list: List<Entry>) = active(list).size

    // ── #2432 the one Install action every surface draws ──────────────────────

    /** Nothing is downloaded: the tap downloads, then installs. */
    const val GET = "Get"

    enum class Act { GET, INSTALL, RESUME, RETRY, RESTART, NONE }

    /** [button] is the caption; [state] the queue entry's own words ("" = in no queue). [Act.NONE] = a queue is already on it. */
    data class Offer(val act: Act, val button: String, val state: String = "",
                     /** The running download's numbers; the row draws them on their own line in place of [state]. */
                     val progress: StoreActivity.Item? = null)

    /** What a surface offers for [key], from the queues and nothing else: Install exists only where an Install-queue entry does. */
    fun offer(m: Model, key: String): Offer {
        m.download.firstOrNull { it.key == key && it.pending }?.let { return Offer(Act.NONE, it.chipText(), "Download queue · " + it.chipText(), if (it.chip == "downloading") it.item else null) }
        val e = m.install.firstOrNull { it.key == key } ?: return Offer(Act.GET, GET)
        val state = "Install queue · " + e.chipText()
        return when {
            e.removed -> Offer(Act.RESTART, "Restart", state)
            e.group == Group.FAILED -> Offer(Act.RETRY, "Retry", state)
            e.group == Group.PAUSED -> Offer(Act.RESUME, "Resume", state)
            e.group == Group.RUNNING || e.chip == WAITING_USER -> Offer(Act.NONE, e.chipText(), state)
            e.group == Group.QUEUED -> Offer(Act.INSTALL, "Install", state)
            else -> Offer(Act.GET, GET)
        }
    }

    // ── the row's icons ──────────────────────────────────────────────────────
    fun canPause(e: Entry) = e.group == Group.QUEUED || e.group == Group.RUNNING && e.queue == Q.DOWNLOAD
    fun canResume(e: Entry, c: Control) = e.group == Group.PAUSED && !c.paused(e.queue)
    fun canStop(e: Entry) = e.pending
    fun canRestart(e: Entry) = e.group == Group.FAILED || e.removed || e.chip == "retry" || e.group == Group.RUNNING && e.queue == Q.DOWNLOAD ||
        // #2432 a downloaded app waiting in the Install queue (an adopted APK) is started from here
        e.group == Group.QUEUED && e.queue == Q.INSTALL && e.chip != WAITING_USER
    fun canTop(e: Entry) = e.group == Group.QUEUED || e.group == Group.PAUSED

    // ── #2432 the compact views: the SAME entries as the Queue page ────────────

    /** What still waits or runs, in the page's order: the Download tab then the Install tab, each Running, Queued, Paused. */
    fun pending(m: Model): List<Entry> = active(m.download).sortedBy { it.group } + active(m.install).sortedBy { it.group }

    /** What ended and is not waiting anywhere, one per app. A stopped entry is History's alone. */
    fun finished(m: Model): List<Entry> {
        val open = pending(m).map { it.key }.toSet()
        return (m.install + m.download).filter { !it.pending && !it.removed && it.key !in open }.distinctBy { it.key }
    }

    /** The Activity list, the Releases line and the header bar: no list or counter of their own. */
    fun view(m: Model): List<StoreActivity.Item> = (pending(m) + finished(m)).map { it.item }

    /** The header's counts over [view]. */
    fun overall(m: Model, updates: Int = 0, notChecked: String? = null) = StoreActivity.overall(view(m), updates, notChecked)

    /** The background card's rows: one per entry of [view], with the [board]'s own figures where it has the app. */
    fun cardRows(m: Model, board: List<JobBoard.Row>): List<JobBoard.Row> {
        val byKey = board.associateBy { it.key }
        return (pending(m) + finished(m)).map { e ->
            val phase = when (e.item.phase) {
                StoreActivity.Phase.DOWNLOADING -> JobBoard.Phase.DOWNLOADING
                StoreActivity.Phase.VERIFYING -> JobBoard.Phase.VERIFYING
                StoreActivity.Phase.INSTALLING -> JobBoard.Phase.INSTALLING
                StoreActivity.Phase.PAUSED -> JobBoard.Phase.PAUSED
                StoreActivity.Phase.DONE -> JobBoard.Phase.DONE
                StoreActivity.Phase.FAILED -> JobBoard.Phase.FAILED
                else -> JobBoard.Phase.QUEUED
            }
            val waits = phase == JobBoard.Phase.QUEUED || phase == JobBoard.Phase.PAUSED
            val slot = if (waits && e.queue == Q.INSTALL) "install" else ""
            byKey[e.key]?.let { it.copy(phase = phase, waitingFor = if (waits) it.waitingFor.ifEmpty { slot } else "") }
                ?: JobBoard.Row(e.key, e.label, phase, bytes = e.item.bytes, total = e.item.total.coerceAtLeast(0), percent = e.item.percent,
                    reason = e.item.reason, waitingFor = slot, installed = phase == JobBoard.Phase.DONE && e.queue == Q.INSTALL,
                    fetched = e.queue == Q.INSTALL)
        }
    }
}
