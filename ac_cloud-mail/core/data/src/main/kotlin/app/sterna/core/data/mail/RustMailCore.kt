package app.sterna.core.data.mail

import android.content.Context
import app.sterna.core.data.db.EmailDao
import app.sterna.core.jmap.JmapAuth
import app.sterna.core.jmap.JmapClient
import app.sterna.core.jmap.model.Email
import app.sterna.core.jmap.model.JmapSession
import com.diegonmarcos.cloudlib.mailcore.MailCore
import com.diegonmarcos.cloudlib.mailcore.MailCoreTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #1837 phase 1: the Rust mail core (libs:mail-core-rs, libmail_core.so) is the sync engine and the store of record of every
 * JMAP account. It mirrors the server whole (every mailbox, every message, newest first, paged; then Mailbox/changes +
 * Email/changes; gap detection: a mailbox's server total vs its local count, the missing ids re-queried; deletes and moves;
 * body prefetch) into its own SQLite store (filesDir/mail-core/mail.db).
 *
 * The Inbox list the UI draws comes from that store: [projectMailbox] reads the store's own feed (the Email objects written
 * after a cursor, in the server's objects verbatim, and the memberships that ended) and writes it, through the SAME
 * [toEntity] mapping every other path uses, into the app's list rows, which the existing repository interface pages
 * (sort orders, unread only, conversation view, snooze, Alerts split, Select all, widgets) unchanged. So the list is the
 * store's, complete and in server order, offline it opens from what is on the phone, and a refresh only ever upserts and
 * removes what the store removed: it never blanks the list.
 *
 * IMAP accounts keep the old path in phase 1 (ImapMailService + the Room cache, unchanged); phase 3 brings them into the core.
 * When the core is not loaded (no libmail_core.so for this ABI), or a pass of it fails, the JMAP account runs the previous
 * Kotlin sync for that pass and the reason is logged (tag MailCore): nothing the app did before is lost.
 */
class RustMailEngine(
    private val dbPath: String,
    private val cursors: ProjectionCursors = ProjectionCursors.InMemory(),
) : ProjectionGatePort {
    private val mutex = Mutex()

    /** #2078 the write-back of a re-parsed reader document, off the open's path. */
    private val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val storeReaderQueued = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** #2078 the accounts the store is known to hold (an account stays until [dropAccount]), so a tick does not ask twice. */
    private val heldAccounts = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** #2078 how long the last change-token read waited for the core's connection (the Sync page's "core read wait"). */
    @Volatile var lastCoreWaitMs: Long = 0
        private set

    private val lastComplete = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, CoreSyncReport>>()
    @Volatile private var loggedUnavailable = false

    /** Null when the core can run in this process, otherwise why not (logged once). */
    fun unavailableReason(): String? {
        val why = MailCore.unavailableReason() ?: return null
        if (!loggedUnavailable) {
            loggedUnavailable = true
            log("core not loaded, JMAP accounts keep the Kotlin sync: $why")
        }
        return why
    }

    /** One sync pass of a JMAP account. [budgetMs] bounds the walks (the rest continues on the next pass). Answers the report. */
    suspend fun sync(
        client: JmapClient,
        session: JmapSession,
        jmapAccountId: String,
        auth: JmapAuth,
        localAccountId: String,
        budgetMs: Long?,
        // One refresh syncs many folders and each asks for a core pass: a COMPLETE pass of this account that finished less than
        // this long ago answers the later ones (the folder projections still run), so a refresh costs one incremental sync, not one per folder.
        coalesceMs: Long = 0L,
        // #2064 step 6: the pass sized by the link and its cost ([SyncScheduler.plan]); null = the fixed pre-#2064 sizes.
        plan: CorePassPlan? = null,
    ): CoreSyncReport = mutex.withLock {
        val last = lastComplete[localAccountId]
        if (coalesceMs > 0 && last != null && System.currentTimeMillis() - last.first < coalesceMs) {
            log("sync $localAccountId: coalesced into the pass of ${System.currentTimeMillis() - last.first} ms ago")
            return@withLock last.second
        }
        ColdStart.awaitRows() // #1952 cold start: every pass of the core talks to the server, so it waits for the painted rows
        ColdStart.network("core")
        withContext(Dispatchers.IO) {
            val transport = transportFor(client, session, jmapAccountId, auth)
            val batch = session.getBatchSize()
            val config = if (plan != null) {
                SyncScheduler.coreConfig(plan, localAccountId, jmapAccountId, client.emailListProperties(), budgetMs)
            } else buildJsonObject {
                put("account", localAccountId)
                put("jmapAccountId", jmapAccountId)
                putJsonArray("properties") { client.emailListProperties().forEach { add(it) } }
                put("queryPage", batch.coerceIn(256, 1000))
                put("getChunk", batch.coerceIn(1, 200))
                put("maxChanges", 500)
                put("prefetchBodies", PREFETCH_BODIES)
                put("prefetchRaw", PREFETCH_BODIES)
                if (budgetMs != null) put("budgetMs", budgetMs)
            }
            val text = MailCore.sync(dbPath, config.toString(), transport).getOrThrow()
            CoreSyncReport.parse(text).also {
                log("sync $localAccountId: ${it.summary}")
                if (it.complete) lastComplete[localAccountId] = System.currentTimeMillis() to it else lastComplete.remove(localAccountId)
            }
        }
    }

    /** The core's view of the app's HTTP client: the JMAP POST and the blob GET, both through [client]. */
    private fun transportFor(client: JmapClient, session: JmapSession, jmapAccountId: String, auth: JmapAuth) = object : MailCoreTransport {
        override fun post(body: String): String = try {
            client.postRawBlocking(session.apiUrl, auth, body)
        } catch (c: CancellationException) {
            MailCoreTransport.error("cancelled")
        } catch (t: Throwable) {
            MailCoreTransport.error(t.message ?: t.javaClass.simpleName)
        }

        override fun download(blobId: String): ByteArray = client.downloadBlobBlocking(session, jmapAccountId, blobId, auth)
    }

    /**
     * #1837 phase 2: the reader document of a message FROM THE STORE, no network: the raw message was downloaded and parsed by the
     * prefetch (or by [fetchRaw]), so an open is one indexed read (budget 100 ms, asserted in the core's tests) and works offline.
     * Null = not in the store yet, or the core is not loaded: the caller keeps the old reader path.
     */
    suspend fun reader(localAccountId: String, emailId: String): CoreReaderDoc? = withContext(Dispatchers.IO) {
        if (MailCore.unavailableReason() != null) return@withContext null
        val started = System.nanoTime()
        val answer = MailCore.query(
            dbPath,
            buildJsonObject { put("op", "reader"); put("account", localAccountId); put("id", emailId) }.toString(),
        ).getOrElse {
            log("reader $localAccountId/$emailId: failed, old reader path: ${it.message}")
            return@withContext null
        }
        val o = JSON.parseToJsonElement(answer).jsonObject
        OpenTrace.span(emailId, "core.wait", o["waitMs"]?.jsonPrimitive?.long ?: 0L)
        OpenTrace.span(emailId, "core.query", (System.nanoTime() - started) / 1_000_000)
        if (o["available"]?.jsonPrimitive?.boolean != true) {
            log("reader $localAccountId/$emailId: not in the store, old reader path")
            return@withContext null
        }
        // #2078 the read never writes: a re-parsed document is stored by the writer connection, in the background.
        if (o["reparsed"]?.jsonPrimitive?.boolean == true) queueStoreReader(localAccountId, emailId)
        CoreReaderDoc(
            emailId = emailId,
            kind = o["kind"]!!.jsonPrimitive.content,
            fragment = o["fragment"]!!.jsonPrimitive.content,
            text = o["text"]?.jsonPrimitive?.content.orEmpty(),
            remoteImages = o["remoteImages"]?.jsonPrimitive?.boolean ?: false,
            encodingProblem = o["encodingProblem"]?.jsonPrimitive?.boolean ?: false,
        ).also {
            log("reader $localAccountId/$emailId: ${it.kind} from the store in ${(System.nanoTime() - started) / 1_000_000} ms" +
                (if (it.encodingProblem) " (encoding problem noted)" else ""))
        }
    }

    private fun queueStoreReader(localAccountId: String, emailId: String) {
        if (!storeReaderQueued.add("$localAccountId\u0000$emailId")) return
        background.launch {
            try {
                MailCore.query(dbPath, buildJsonObject { put("op", "storeReader"); put("account", localAccountId); put("id", emailId) }.toString())
                    .getOrThrow()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log("storeReader $localAccountId/$emailId: ${t.message}")
            } finally {
                storeReaderQueued.remove("$localAccountId\u0000$emailId")
            }
        }
    }

    /** #2078 the store's change counter: equal to the last value seen means nothing was written since. One row, open-path connection. */
    override suspend fun changeToken(): Long = withContext(Dispatchers.IO) {
        val o = JSON.parseToJsonElement(MailCore.query(dbPath, """{"op":"changeToken"}""").getOrThrow()).jsonObject
        lastCoreWaitMs = o["waitMs"]?.jsonPrimitive?.long ?: 0L
        o["seq"]!!.jsonPrimitive.long
    }

    /** #2078 the mailboxes of [localAccountId] holding a message or an ended membership newer than [sinceSeq], and the counter read with them. */
    override suspend fun dirtyMailboxes(localAccountId: String, sinceSeq: Long): Pair<Set<String>, Long> = withContext(Dispatchers.IO) {
        val q = buildJsonObject { put("op", "dirtyMailboxes"); put("account", localAccountId); put("sinceSeq", sinceSeq) }
        val o = JSON.parseToJsonElement(MailCore.query(dbPath, q.toString()).getOrThrow()).jsonObject
        o["mailboxes"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet() to o["seq"]!!.jsonPrimitive.long
    }

    /** #2078 the message's stored RFC 5322 bytes (the phone builds its own body from them, no network); null when the store lacks them. */
    suspend fun raw(localAccountId: String, emailId: String): ByteArray? = withContext(Dispatchers.IO) {
        val q = buildJsonObject { put("op", "raw"); put("account", localAccountId); put("id", emailId) }
        val o = JSON.parseToJsonElement(MailCore.query(dbPath, q.toString()).getOrThrow()).jsonObject
        if (o["available"]?.jsonPrimitive?.boolean != true) null
        else java.util.Base64.getDecoder().decode(o["raw"]!!.jsonPrimitive.content)
    }

    /** Download, parse and store the raw message of [emailIds] (a message opened before the prefetch reached it). Answers how many landed. */
    suspend fun fetchRaw(
        client: JmapClient,
        session: JmapSession,
        jmapAccountId: String,
        auth: JmapAuth,
        localAccountId: String,
        emailIds: List<String>,
    ): Int = withContext(Dispatchers.IO) {
        val args = buildJsonObject {
            put("account", localAccountId)
            put("jmapAccountId", jmapAccountId)
            putJsonArray("ids") { emailIds.forEach { add(it) } }
        }
        val text = MailCore.fetchRaw(dbPath, args.toString(), transportFor(client, session, jmapAccountId, auth)).getOrElse {
            log("fetchRaw $localAccountId: failed: ${it.message}")
            return@withContext 0
        }
        val o = JSON.parseToJsonElement(text).jsonObject
        val fetched = o["fetched"]?.jsonPrimitive?.int ?: 0
        log("fetchRaw $localAccountId: fetched=$fetched failed=${o["failed"]?.jsonPrimitive?.int ?: 0} ${o["error"]?.jsonPrimitive?.content.orEmpty()}")
        fetched
    }

    /** The account ids the store holds rows for. */
    suspend fun storedAccounts(): List<String> = withContext(Dispatchers.IO) {
        val o = JSON.parseToJsonElement(MailCore.query(dbPath, """{"op":"accounts"}""").getOrThrow()).jsonObject
        o["ids"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty().also { heldAccounts.addAll(it) }
    }

    /** #2078 whether the store holds [localAccountId]: asked once, then remembered until the account is dropped. */
    suspend fun accountHeld(localAccountId: String): Boolean = localAccountId in heldAccounts || storedAccounts().contains(localAccountId)

    /** #1837 phase 3: the ids the core's FTS5 index finds for [text] in one account, newest first; null when the core is off or fails. */
    suspend fun searchIds(localAccountId: String, text: String, limit: Int): List<String>? = withContext(Dispatchers.IO) {
        if (MailCore.unavailableReason() != null) return@withContext null
        runCatching {
            val q = buildJsonObject { put("op", "search"); put("account", localAccountId); put("text", text); put("limit", limit) }
            JSON.parseToJsonElement(MailCore.query(dbPath, q.toString()).getOrThrow()).jsonObject["rows"]!!.jsonArray
                .map { it.jsonObject["id"]!!.jsonPrimitive.content }
        }.onFailure { log("search $localAccountId: core failed, Room index only: ${it.message}") }.getOrNull()
    }

    /**
     * #2064 step 5: the content this store holds per message (real bytes per table), for the content ledger. Null when the
     * core cannot answer (an older core without the op, or no core): the ledger then counts what it can see.
     */
    suspend fun contentRows(localAccountId: String): List<ContentLedger.CoreContent>? = withContext(Dispatchers.IO) {
        runCatching {
            val o = JSON.parseToJsonElement(
                MailCore.query(dbPath, buildJsonObject { put("op", "contentRows"); put("account", localAccountId) }.toString()).getOrThrow(),
            ).jsonObject
            o["rows"]!!.jsonArray.map { r ->
                val x = r.jsonObject
                ContentLedger.CoreContent(
                    emailId = x["id"]!!.jsonPrimitive.content,
                    receivedMs = x["receivedMs"]!!.jsonPrimitive.long,
                    bodyBytes = x["body"]!!.jsonPrimitive.long,
                    rawBytes = x["raw"]!!.jsonPrimitive.long,
                    docBytes = x["doc"]!!.jsonPrimitive.long,
                )
            }
        }.onFailure { log("contentRows $localAccountId: ${it.message}") }.getOrNull()
    }

    /** #2064 step 5: delete what the content ledger evicted ([kinds] per id: CORE_BODY, CORE_RAW, CORE_DOC). Headers stay. */
    suspend fun evictContent(localAccountId: String, kinds: Map<String, Set<String>>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                MailCore.query(
                    dbPath,
                    buildJsonObject {
                        put("op", "evictContent"); put("account", localAccountId)
                        put("items", kotlinx.serialization.json.JsonArray(kinds.map { (id, k) ->
                            buildJsonObject {
                                put("id", id)
                                put("kinds", kotlinx.serialization.json.JsonArray(k.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                            }
                        }))
                    }.toString(),
                ).getOrThrow()
            }.onFailure { log("evictContent $localAccountId: ${it.message}") }
        }
    }

    /** Every row of an account that left the app. */
    suspend fun dropAccount(localAccountId: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            MailCore.query(dbPath, buildJsonObject { put("op", "dropAccount"); put("account", localAccountId) }.toString()).getOrThrow()
            cursors.dropAccount(localAccountId)
            lastComplete.remove(localAccountId)
            heldAccounts.remove(localAccountId)
        }
    }

    /** The mailbox the store files each of [ids] under ([FolderFiling]); a message the store does not know is absent. Empty on any failure. */
    suspend fun primaries(localAccountId: String, ids: List<String>): Map<String, String> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyMap()
        runCatching {
            val q = buildJsonObject {
                put("op", "primaries"); put("account", localAccountId)
                put("ids", kotlinx.serialization.json.JsonArray(ids.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            }
            JSON.parseToJsonElement(MailCore.query(dbPath, q.toString()).getOrThrow()).jsonObject["primary"]?.jsonObject.orEmpty()
                .mapValues { it.value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    /** The store's per-mailbox counts of an account (local, unread, the server's totals, complete, gaps found). */
    suspend fun counts(localAccountId: String): Map<String, CoreMailboxCount> = withContext(Dispatchers.IO) {
        val o = JSON.parseToJsonElement(
            MailCore.query(dbPath, buildJsonObject { put("op", "counts"); put("account", localAccountId) }.toString()).getOrThrow(),
        ).jsonObject
        o.mapValues { (_, v) ->
            val m = v.jsonObject
            CoreMailboxCount(
                local = m["local"]!!.jsonPrimitive.int,
                primaryLocal = m["primaryLocal"]?.jsonPrimitive?.int ?: m["local"]!!.jsonPrimitive.int,
                unread = m["unread"]!!.jsonPrimitive.int,
                serverTotal = m["serverTotal"]!!.jsonPrimitive.int,
                complete = m["complete"]!!.jsonPrimitive.boolean,
                gapsFound = m["gapsFound"]!!.jsonPrimitive.int,
                name = m["name"]?.jsonPrimitive?.contentOrNull,
                role = m["role"]?.jsonPrimitive?.contentOrNull,
                serverUnread = m["serverUnread"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }

    /** #2077 per mailbox: how many messages have a downloaded body on the phone (the Sync page). Local, no network. */
    suspend fun bodyCounts(localAccountId: String): Map<String, Int> = withContext(Dispatchers.IO) {
        JSON.parseToJsonElement(
            MailCore.query(dbPath, buildJsonObject { put("op", "bodyCounts"); put("account", localAccountId) }.toString()).getOrThrow(),
        ).jsonObject.mapValues { it.value.jsonPrimitive.int }
    }

    /** A list query of the store, answered as the core's JSON (flat / thread / sender / domain, server order). */
    suspend fun list(localAccountId: String, mailboxId: String, group: String, offset: Int, limit: Int, unreadOnly: Boolean): String =
        withContext(Dispatchers.IO) {
            MailCore.query(
                dbPath,
                buildJsonObject {
                    put("op", "list"); put("account", localAccountId); put("mailbox", mailboxId); put("group", group)
                    put("offset", offset); put("limit", limit); put("unreadOnly", unreadOnly)
                }.toString(),
            ).getOrThrow()
        }

    /**
     * Bring the app's list rows of ([localAccountId], [mailboxId]) to the store's: every Email object the store wrote after this
     * mailbox's cursor is upserted (mapped by [toEntity], as every fetch path maps it), every membership that ended is removed
     * where the app still files it in this mailbox, then the cursor moves. [isProtected] spares a row the user changed a moment
     * ago (its server echo comes with the next pass). When the counts still differ afterwards (the app's rows were cleared,
     * or another path filed a row elsewhere) the mailbox is re-fed from the start; rows the store does not hold are removed
     * only once the store's walk of this mailbox is complete, so a first sync in progress never shortens the list.
     */
    suspend fun projectMailbox(
        localAccountId: String,
        mailboxId: String,
        emailDao: EmailDao,
        isProtected: (String) -> Boolean,
        beforeWrite: suspend () -> Unit,
        // #2078 false: only the feed is applied (the 1 s tick of an unchanged-but-dirty mailbox); the count compare, the member walk
        // and the re-feed belong to the reconcile ([ProjectionGate]).
        reconcile: Boolean = true,
        // #2078 the account's counts, read ONCE per pass by the caller; null reads them here (one call per mailbox, as before).
        countsOf: (suspend () -> Map<String, CoreMailboxCount>)? = null,
    ): Projection = withContext(Dispatchers.IO) {
        val upserted = ArrayList<String>()
        val removed = ArrayList<String>()
        var rounds = 0
        // #2064 step 3: the cursor in sterna.db (written with the rows) first; the older SharedPreferences cursor once, as a fallback.
        val stored = roomCursor(emailDao, localAccountId, mailboxId)
        var (seq, id) = stored ?: cursors.load(localAccountId, mailboxId) ?: (0L to "")
        val startCursor = seq to id
        var complete = true
        var mismatch = false
        while (true) {
            rounds++
            val start = seq
            while (true) {
                val page = feed(localAccountId, mailboxId, seq, id)
                // #2078 an empty page needs no Room read at all.
                val inRoom = if (page.emails.isEmpty() && page.moved.isEmpty() && page.removed.isEmpty()) hashSetOf() else emailDao.idsForMailbox(localAccountId, mailboxId).toHashSet()
                val plan = FolderFiling.plan(mailboxId, page.emails, page.moved, page.removed, page.primary, inRoom, isProtected)
                if (plan.rows.isNotEmpty() || plan.gone.isNotEmpty()) {
                    beforeWrite()
                    // #1837: beside the row (filed under its primary mailbox) the message's whole set of server mailboxes, so a label lists it too.
                    val memberships = plan.rows.filter { it.first.mailboxIds.isNotEmpty() }.associate { it.first.id to it.first.mailboxIds.keys }
                    emailDao.applyProjectionAt(
                        localAccountId, mailboxId, plan.gone,
                        plan.rows.map { (e, filedUnder) -> e.toEntity(localAccountId, filedUnder) }, memberships,
                        page.nextSeq, page.nextId,
                    )
                    plan.rows.forEach { (e, filedUnder) -> if (filedUnder == mailboxId && e.id !in inRoom) upserted += e.id }
                    removed += plan.gone
                }
                seq = page.nextSeq
                id = page.nextId
                if (!page.more) break
            }
            // #2078 the cursor is written when it moved (or was never stored in Room): an idle tick writes nothing.
            if ((seq to id) != startCursor || stored == null) {
                cursors.save(localAccountId, mailboxId, seq, id)
                runCatching { emailDao.saveProjectionCursor(localAccountId, mailboxId, seq, id) }
            }
            if (!reconcile) break
            val count = (countsOf?.invoke() ?: counts(localAccountId))[mailboxId]
            complete = count?.complete == true
            val roomIds = emailDao.idsForMailbox(localAccountId, mailboxId).toHashSet()
            // The rows this mailbox owns are those the filing rule gives it (a message also in the Inbox is the Inbox's), not all its members.
            // The memberships too: the extra rows this mailbox holds through `email_mailboxes` must be the ones the store lists for it.
            val heldHere = emailDao.membershipIdsForMailbox(localAccountId, mailboxId).filter { it !in roomIds }.toHashSet()
            if (count == null || (count.primaryLocal == roomIds.size && count.local - count.primaryLocal == heldHere.size)) {
                mismatch = false
                break
            }
            mismatch = true
            val (inStore, filedHere) = members(localAccountId, mailboxId)
            if (count.complete) {
                val extra = roomIds.filter { it !in inStore && !isProtected(it) }
                if (extra.isNotEmpty()) {
                    beforeWrite()
                    emailDao.applyDelta(localAccountId, extra, emptyList())
                    removed += extra
                }
            }
            // Missing = rows the store files here that the app lacks; misfiled = rows the app holds here that the rule files elsewhere.
            val missing = filedHere.any { it !in roomIds } || roomIds.any { it in inStore && it !in filedHere } ||
                inStore.any { it !in roomIds && it !in filedHere && it !in heldHere }
            // Re-feed from the start once when the app lacks rows the store has; never loop on a row another path re-files.
            if (!missing || rounds > 1 || start == 0L) break
            seq = 0L
            id = ""
        }
        Projection(upserted, removed, complete, mismatch).also {
            if (it.upserted.isNotEmpty() || it.removed.isNotEmpty()) {
                log("projected $localAccountId/$mailboxId: +${it.upserted.size} -${it.removed.size}")
            }
        }
    }

    private suspend fun roomCursor(emailDao: EmailDao, account: String, mailbox: String): Pair<Long, String>? = runCatching {
        val seq = emailDao.projectionCursorSeq(account, mailbox) ?: return@runCatching null
        seq to (emailDao.projectionCursorLastId(account, mailbox) ?: "")
    }.getOrNull()

    /** Every member id of the mailbox, and the ones of them the filing rule ([FolderFiling]) files under it. */
    private suspend fun members(localAccountId: String, mailboxId: String): Pair<Set<String>, Set<String>> {
        val o = JSON.parseToJsonElement(
            MailCore.query(dbPath, buildJsonObject { put("op", "members"); put("account", localAccountId); put("mailbox", mailboxId) }.toString())
                .getOrThrow(),
        ).jsonObject
        fun ids(k: String) = o[k]?.jsonArray?.map { it.jsonPrimitive.content }?.toHashSet().orEmpty()
        return ids("ids") to ids("primaryIds")
    }

    private fun feed(localAccountId: String, mailboxId: String, seq: Long, id: String): FeedPage {
        val q = buildJsonObject {
            put("op", "changes"); put("account", localAccountId); put("mailbox", mailboxId)
            put("sinceSeq", seq); put("sinceId", id); put("limit", FEED_PAGE)
        }
        val o = JSON.parseToJsonElement(MailCore.query(dbPath, q.toString()).getOrThrow()).jsonObject
        return FeedPage(
            emails = o["emails"]!!.jsonArray.map { JSON.decodeFromJsonElement<Email>(it) },
            moved = o["moved"]?.jsonArray.orEmpty().map { JSON.decodeFromJsonElement<Email>(it) },
            primary = o["primary"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content },
            removed = o["removed"]!!.jsonArray.map { it.jsonPrimitive.content },
            nextSeq = o["nextSeq"]!!.jsonPrimitive.long,
            nextId = o["nextId"]!!.jsonPrimitive.content,
            more = o["more"]!!.jsonPrimitive.boolean,
        )
    }

    private class FeedPage(
        val emails: List<Email>,
        val moved: List<Email>,
        val primary: Map<String, String>,
        val removed: List<String>,
        val nextSeq: Long,
        val nextId: String,
        val more: Boolean,
    )

    /** [complete]: the store has walked this whole mailbox, so what is projected is the whole folder (false = a partial first sync). */
    class Projection(val upserted: List<String>, val removed: List<String>, val complete: Boolean = true, val mismatch: Boolean = false)

    /** Where each mailbox's projection cursor (store seq, last id) is kept. */
    interface ProjectionCursors {
        fun load(account: String, mailbox: String): Pair<Long, String>?
        fun save(account: String, mailbox: String, seq: Long, id: String)
        fun dropAccount(account: String)

        class InMemory : ProjectionCursors {
            private val m = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
            override fun load(account: String, mailbox: String) = m["$account\u0000$mailbox"]
            override fun save(account: String, mailbox: String, seq: Long, id: String) {
                m["$account\u0000$mailbox"] = seq to id
            }
            override fun dropAccount(account: String) {
                m.keys.removeIf { it.startsWith("$account\u0000") }
            }
        }

        /** Persisted, so a process death does not re-feed every row. */
        class Prefs(context: Context) : ProjectionCursors {
            private val prefs = context.getSharedPreferences("mail_core_projection", Context.MODE_PRIVATE)
            override fun load(account: String, mailbox: String): Pair<Long, String>? {
                val raw = prefs.getString("$account\u0000$mailbox", null) ?: return null
                val split = raw.split('\n', limit = 2)
                return split[0].toLongOrNull()?.let { it to split.getOrElse(1) { "" } }
            }
            override fun save(account: String, mailbox: String, seq: Long, id: String) {
                prefs.edit().putString("$account\u0000$mailbox", "$seq\n$id").apply()
            }
            override fun dropAccount(account: String) {
                val e = prefs.edit()
                prefs.all.keys.filter { it.startsWith("$account\u0000") }.forEach { e.remove(it) }
                e.apply()
            }
        }
    }

    companion object {
        /** Bodies the core prefetches per mailbox (the newest), for the reader to open offline. */
        const val PREFETCH_BODIES = 30
        /** Rows one projection feed page carries. */
        const val FEED_PAGE = 500
        /** How long an interactive refresh lets the core walk before it shows what it has (the worker continues). */
        const val INTERACTIVE_BUDGET_MS = 8_000L
        /** A complete core pass of an account answers the folder syncs of the same refresh within this long. */
        const val COALESCE_MS = 4_000L
        /** How long one background pass of the worker may walk. */
        const val WORKER_BUDGET_MS = 8 * 60_000L

        private val JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }

        /**
         * The Gmail-like reading document around a reader [fragment] (the core owns the stylesheet: Roboto 14 px, Gmail's colours,
         * images and tables fit the width, `pre` keeps its alignment). Pure: it reads no store. Null when the core is not loaded.
         */
        fun wrap(kind: String, fragment: String, theme: CoreReaderTheme): String? {
            if (MailCore.unavailableReason() != null) return null
            val q = buildJsonObject {
                put("op", "wrap"); put("kind", kind); put("fragment", fragment)
                put("dark", theme.dark); put("bg", theme.background); put("fg", theme.text); put("link", theme.link)
                put("images", true); put("top", theme.topSpacerCss); put("bottom", theme.bottomSpacerCss)
                put("quoteLabel", theme.quoteLabel)
            }
            val answer = MailCore.query(":memory:", q.toString()).getOrElse {
                log("wrap: failed, old reader path: ${it.message}")
                return null
            }
            return runCatching { JSON.parseToJsonElement(answer).jsonObject["doc"]?.jsonPrimitive?.content }.getOrNull()
        }

        fun log(message: String) {
            runCatching { android.util.Log.i("MailCore", message) }
        }

        fun create(context: Context): RustMailEngine {
            CoreCompose.install()
            return RustMailEngine(java.io.File(context.filesDir, "mail-core/mail.db").path, ProjectionCursors.Prefs(context))
        }
    }
}

/** One mailbox's line of the store's counts. */
data class CoreMailboxCount(
    val local: Int,
    val primaryLocal: Int,
    val unread: Int,
    val serverTotal: Int,
    val complete: Boolean,
    val gapsFound: Int,
    /** #2076 the folder's name and role as the core's store holds them, and the server's unread count: what rebuilds a lost folder list. */
    val name: String? = null,
    val role: String? = null,
    val serverUnread: Int = 0,
)

/** What one core sync pass did (the core's JSON report, the fields the app logs and shows). */
data class CoreSyncReport(
    val mode: String,
    val fetched: Int,
    val removed: Int,
    val walks: Int,
    val gaps: Int,
    val bodies: Int,
    val requests: Int,
    val ms: Long,
    val complete: Boolean,
    val raw: JsonObject,
    /** #2064 step 6: never-walked mailboxes whose newest headers came first; mailboxes the queryChanges verifier confirmed. */
    val heads: Int = 0,
    val verified: Int = 0,
) {
    /** #2078 mailboxes the pass added, renamed or removed: the folder list in Room must be re-seeded. */
    val mailboxesChanged: Int get() = (raw["mailboxesChanged"]?.jsonPrimitive?.intOrNull ?: 0) + (raw["mailboxesRemoved"]?.jsonPrimitive?.intOrNull ?: 0)

    val summary: String
        get() = "mode=$mode fetched=$fetched removed=$removed walks=$walks gaps=$gaps bodies=$bodies requests=$requests " +
            "${ms}ms complete=$complete heads=$heads verified=$verified"

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        fun parse(text: String): CoreSyncReport {
            val o = JSON.parseToJsonElement(text).jsonObject
            fun i(k: String) = o[k]?.jsonPrimitive?.int ?: 0
            val walks = o["walks"]?.jsonArray.orEmpty()
            return CoreSyncReport(
                mode = o["mode"]?.jsonPrimitive?.content.orEmpty(),
                fetched = i("fetched"),
                removed = i("removed"),
                walks = walks.size,
                gaps = walks.sumOf { it.jsonObject["missing"]?.jsonPrimitive?.int ?: 0 },
                bodies = i("bodies"),
                requests = i("requests"),
                ms = o["ms"]?.jsonPrimitive?.long ?: 0L,
                complete = o["complete"]?.jsonPrimitive?.boolean ?: false,
                raw = o,
                heads = i("heads"),
                verified = i("verified"),
            )
        }
    }
}

/** A message's reader document as the core stored it: [fragment] is sanitised HTML (inline images embedded), [kind] "html" or "text". */
data class CoreReaderDoc(
    val emailId: String,
    val kind: String,
    val fragment: String,
    val text: String,
    val remoteImages: Boolean,
    val encodingProblem: Boolean,
)

/** What the screen tells the core about the page: theme colours (CSS hex), the two spacers (CSS lengths) and the quote button's words. */
data class CoreReaderTheme(
    val dark: Boolean,
    val background: String,
    val text: String,
    val link: String,
    val topSpacerCss: String,
    val bottomSpacerCss: String,
    val quoteLabel: String,
)
