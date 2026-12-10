package app.sterna.ui.inbox

import app.sterna.core.data.mail.NoNetwork
import app.sterna.core.data.mail.NetworkOnOpenPathException
import app.sterna.core.jmap.model.Email
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2077 offline conversation expansion and the local refresh, in the screens' own layer. Each test runs its mutant too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalFirst2077Test {
    private val key = ThreadKey("acc", "T1")
    private val scope = ListScope(viewedMailboxIds = listOf("inbox"), sentMailboxes = listOf("acc" to "sent"))
    private val phone = listOf(
        Email(id = "m1", accountId = "acc", mailboxId = "inbox", threadId = "T1", receivedAt = "2026-12-01T10:00:00Z"),
        Email(id = "m2", accountId = "acc", mailboxId = "inbox", threadId = "T1", receivedAt = "2026-12-02T10:00:00Z"),
        Email(id = "m3", accountId = "acc", mailboxId = "sent", threadId = "T1", receivedAt = "2026-12-03T10:00:00Z"),
    )

    /** A read of the phone's table: what Room answers with the network gone. */
    private fun localRead(accountId: String, folders: List<String>, threadKey: String): Flow<List<Email>> =
        flowOf(phone.filter { it.accountId == accountId && it.mailboxId in folders && (it.threadId ?: it.id) == threadKey })

    /** A read that waits for a server, as the expansion did online only. */
    private fun networkRead(accountId: String, folders: List<String>, threadKey: String): Flow<List<Email>> = flow {
        NoNetwork.check("thread-get")
        emit(phone)
    }

    private suspend fun opened(read: (String, List<String>, String) -> Flow<List<Email>>): List<String> =
        withContext(NoNetwork) {
            ThreadMemberStream.members(
                expanded = MutableStateFlow(setOf(key)), scope = MutableStateFlow(scope), snoozed = MutableStateFlow(emptySet()),
                fallbackAccountId = { "acc" }, read = read,
            ).first()[key].orEmpty().map { it.id }
        }

    @Test fun `expanding a conversation with the phone offline opens its messages from the local table`() = runTest {
        assertEquals(listOf("m3", "m2", "m1").toSet(), opened(::localRead).toSet())
    }

    @Test fun `mutation - an expansion that waits on the server is caught offline`() = runTest {
        val r = runCatching { opened(::networkRead) }
        assertTrue("the tripwire fires on the mutant", r.exceptionOrNull() is NetworkOnOpenPathException)
    }

    // ---- the local refresh --------------------------------------------------------------------------------------------------

    @Test fun `the local refresh re-reads once a second, the viewed folders and each account's Sent`() {
        assertEquals(1_000L, LocalViewRefresh.INTERVAL_MS)
        val t = LocalViewRefresh.targets(listOf("acc", "other", "acc"), scope)
        assertEquals(listOf("acc", "other"), t.map { it.accountId })
        assertEquals(listOf("inbox", "sent"), t.first { it.accountId == "acc" }.mailboxIds)
        assertEquals(listOf("inbox"), t.first { it.accountId == "other" }.mailboxIds)
        assertTrue("nothing viewed, nothing re-read", LocalViewRefresh.targets(listOf("acc"), ListScope()).isEmpty())
    }

    // ---- wiring: the screens read local first and never wait --------------------------------------------------------------

    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }
    private fun app(rel: String) = File(root, "app/src/main/kotlin/app/sterna/$rel").readText()

    /** The unfold reads the store before it asks the server for anything. */
    private fun localBeforeNetwork(vm: String): Boolean {
        val body = vm.substringAfter("private suspend fun expandThread(").substringBefore("\n    }\n")
        val local = body.indexOf("repo.projectLocal(")
        val net = body.indexOf("repo.fetchThreadMembers(")
        return local in 0 until net
    }

    @Test fun `expansion projects the store before any server call and the list refreshes locally every second`() {
        val vm = app("ui/inbox/InboxViewModel.kt")
        assertTrue(localBeforeNetwork(vm))
        assertTrue("observeLocalStore() runs from init", "        observeLocalStore()\n" in vm)
        val loop = vm.substringAfter("private fun observeLocalStore()").substringBefore("\n    }\n")
        assertTrue("projectLocalAll" in loop && "repo.projectLocal(t.accountId, t.mailboxIds)" in loop && "LocalViewRefresh.INTERVAL_MS" in loop)
        assertFalse("no server call in the loop", "fetch" in loop || "refresh(" in loop)
    }

    @Test fun `mutation - an expansion that asks the server first is caught`() {
        val vm = app("ui/inbox/InboxViewModel.kt")
        val swapped = vm.replace("repo.projectLocal(acc, listScope.value.folders(acc))", "repo.fetchThreadMembers(x)")
        assertFalse(localBeforeNetwork(swapped))
    }

    @Test fun `no sync page or strip code path touches a server`() {
        for (f in listOf("ui/sync/SyncViewModel.kt", "ui/sync/SyncScreen.kt", "ui/sync/SyncStatusStrip.kt", "ui/sync/SyncFormat.kt")) {
            val s = app(f)
            assertFalse("$f reaches a server", listOf("checkNewMail(", "connect(", "fetchSession", "drainFetchQueue(", "JmapClient").any { it in s })
        }
    }

    @Test fun `the one second clock is started once at app start and is not gated on the foreground`() {
        val loop = app("mail/MailCheckLoop.kt")
        assertTrue("OneSecondChecker(scope, repo.monitor)" in loop && "repo.checkNewMail(creds)" in loop)
        assertFalse(listOf("ProcessLifecycleOwner", "isForeground", "onStart", "Lifecycle").any { it in loop })
        assertTrue("MailCheckLoop.start(this, container)" in app("SternaApplication.kt"))
        // The JMAP push (EventSource) is kept beside the clock.
        assertTrue("PushService" in File(root, "app/src/main/AndroidManifest.xml").readText())
    }
}
