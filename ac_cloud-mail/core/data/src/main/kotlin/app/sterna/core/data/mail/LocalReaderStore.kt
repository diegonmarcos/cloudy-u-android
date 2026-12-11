package app.sterna.core.data.mail

import app.sterna.core.jmap.model.Email
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * #1869 everything the reader's FIRST frame needs, read from local storage in ONE hop. [Hit] carries a body the page
 * can paint (Room's body cache, or this process's decrypted copy); [Miss] carries only what the list row knew. Neither
 * ever came from the network: [LocalReaderStore.snapshot] runs under [NoNetwork], so a server call reached from here
 * throws instead of waiting (and the read answers a [Miss]).
 *
 * The Rust core's document ([coreDoc]) rides along only when it is ALREADY stored at snapshot time; it is never fetched
 * here and never swapped in after the page is painted.
 */
sealed interface ReaderSnapshot {
    /** The cached list row: sender, subject, folder. Null when the row is gone too. */
    val header: Email?
    val coreDoc: CoreReaderDoc?
    val snoozedUntil: Long?

    /** #2078 the mailboxes the message is filed in (the reader's tag chips), read with the rest; null = not known, ask later. */
    val memberships: Set<String>?

    data class Hit(
        override val header: Email?,
        val body: MessageBody,
        override val coreDoc: CoreReaderDoc?,
        override val snoozedUntil: Long?,
        override val memberships: Set<String>? = null,
    ) : ReaderSnapshot

    data class Miss(
        override val header: Email?,
        override val coreDoc: CoreReaderDoc?,
        override val snoozedUntil: Long?,
        override val memberships: Set<String>? = null,
    ) : ReaderSnapshot
}

/** The local reads a snapshot is made of. Implemented by [MailRepository] over Room, its memory caches and the core
 *  store; every method takes the ACCOUNT ID only, never credentials (no keystore decrypt on the open path). */
interface LocalReaderPort {
    /** This process's decrypted copy of an OpenPGP message (memory only, never persisted). */
    suspend fun decrypted(accountId: String, emailId: String): MessageBody?

    /** The stored body, read state reconciled with the row; ciphertext comes back marked [MessageCrypto.Locked]. */
    suspend fun storedBody(accountId: String, emailId: String): MessageBody?

    suspend fun header(accountId: String, emailId: String): Email?

    suspend fun storedCoreDoc(accountId: String, emailId: String): CoreReaderDoc?

    suspend fun snoozedUntil(accountId: String, emailId: String): Long?

    /** #2078 the message's mailbox set from the local store (two point reads); null when it cannot be read here. */
    suspend fun memberships(accountId: String, emailId: String): Set<String>? = null
}

class LocalReaderStore(
    private val port: LocalReaderPort,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * One IO hop, every read guarded: a read that fails is a missing piece, never a failed open. #2078 the reads run in PARALLEL
     * (header, core document, snooze, body), so the slowest of them is the snapshot's cost, not their sum. The core document has a
     * [CORE_DOC_DEADLINE_MS] deadline when a body is already in hand: past it the page paints the body with the older document
     * builder (logged `core-doc-timeout`); the document is chosen ONCE, here, before the paint, and never swapped after (#1869).
     * With no body at all the core document is the only source, so it is awaited.
     */
    suspend fun snapshot(accountId: String, emailId: String): ReaderSnapshot = withContext(io + NoNetwork) {
        val t0 = System.nanoTime()
        coroutineScope {
            val header = async { timed(emailId, "snap.header") { guarded { port.header(accountId, emailId) } } }
            // Detached: a read stuck in the core cannot be interrupted, and the snapshot must be able to stop waiting for it.
            val core = detached.async { timed(emailId, "snap.core") { guarded { port.storedCoreDoc(accountId, emailId) } } }
            val snooze = async { timed(emailId, "snap.snooze") { guarded { port.snoozedUntil(accountId, emailId) } } }
            val body = async { timed(emailId, "snap.body") { guarded { port.decrypted(accountId, emailId) } ?: guarded { port.storedBody(accountId, emailId) } } }
            val members = async { timed(emailId, "snap.members") { guarded { port.memberships(accountId, emailId) } } }
            val bodyNow = body.await()
            val coreDoc = if (bodyNow == null) core.await() else {
                val inTime = withTimeoutOrNull(CORE_DOC_DEADLINE_MS) { core.await() ?: NO_DOC }
                if (inTime == null) { OpenTrace.span(emailId, "core-doc-timeout", CORE_DOC_DEADLINE_MS); null } else inTime.takeIf { it !== NO_DOC }
            }
            OpenTrace.span(emailId, "snap", (System.nanoTime() - t0) / 1_000_000)
            val h = header.await()
            val sn = snooze.await()
            val mem = members.await()
            if (bodyNow != null) ReaderSnapshot.Hit(h, bodyNow, coreDoc, sn, mem) else ReaderSnapshot.Miss(h, coreDoc, sn, mem)
        }
    }

    /** #2078 how long one read of the snapshot took, for the open trace. */
    private inline fun <T> timed(emailId: String, step: String, read: () -> T): T {
        val t0 = System.nanoTime()
        try { return read() } finally { OpenTrace.span(emailId, step, (System.nanoTime() - t0) / 1_000_000) }
    }

    private companion object {
        /** How long the core's stored document may take when a body is already in hand. */
        const val CORE_DOC_DEADLINE_MS = 150L
        val NO_DOC = CoreReaderDoc(emailId = "", kind = "", fragment = "", text = "", remoteImages = false, encodingProblem = false)
    }

    private val detached = CoroutineScope(SupervisorJob() + io + NoNetwork)

    private suspend fun <T> guarded(read: suspend () -> T?): T? = try {
        read()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Throwable) {
        null
    }
}
