package app.sterna.core.data.mail

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * #2078 the mailbox list the reader's tag chips wait on: rows first, one aggregate for the process, one collection per account.
 *
 * Planted defects that turn it red (test/mutations-2078.json): the unread flow no longer starts with an empty map, so nothing emits
 * until the aggregate has run (`directory-no-rows-first`); the aggregate is subscribed once per collector instead of once
 * (`directory-aggregate-unshared`).
 */
class MailboxDirectory2078Test {
    private fun merge(rows: List<String>, unread: Map<String, Int>) = rows.map { it + (unread[it]?.let { n -> ":$n" } ?: "") }

    @Test fun `the first emission has the names while the unread aggregate never emits`() = runTest {
        val dir = MailboxDirectory<String, String>(
            scope = backgroundScope,
            rows = { flowOf(listOf("Inbox", "Archive")) },
            unreadAll = flow { awaitCancellation() },
            merge = ::merge,
        )
        val first = withTimeoutOrNull(1_000) { dir.observe("a").first() }
        assertNotNull("no emission while the aggregate was still running: the tags would wait for it", first)
        assertEquals(listOf("Inbox", "Archive"), first)
    }

    @Test fun `the live counts follow once the aggregate has run, per account`() = runTest {
        val unread = MutableStateFlow<Map<String, Map<String, Int>>>(mapOf("a" to mapOf("Inbox" to 3), "b" to mapOf("Inbox" to 9)))
        val dir = MailboxDirectory<String, String>(backgroundScope, { flowOf(listOf("Inbox", "Archive")) }, unread, ::merge)
        val seen = mutableListOf<List<String>>()
        backgroundScope.launch { dir.observe("a").collect { seen += it } }
        advanceUntilIdle()
        assertEquals(listOf("Inbox:3", "Archive"), seen.last())
        unread.value = mapOf("a" to mapOf("Inbox" to 2, "Archive" to 1))
        advanceUntilIdle()
        assertEquals(listOf("Inbox:2", "Archive:1"), seen.last())
    }

    @Test fun `many subscribers of two accounts cause one aggregate subscription and one rows collection per account`() = runTest {
        var aggregate = 0
        var rowsA = 0
        val dir = MailboxDirectory<String, String>(
            scope = backgroundScope,
            rows = { account -> flow { if (account == "a") rowsA++; emit(listOf("Inbox")); awaitCancellation() } },
            unreadAll = flow { aggregate++; emit(mapOf("a" to mapOf("Inbox" to 1))); awaitCancellation() },
            merge = ::merge,
        )
        repeat(5) { backgroundScope.launch { dir.observe("a").collect { } } }
        repeat(3) { backgroundScope.launch { dir.observe("b").collect { } } }
        advanceUntilIdle()
        assertEquals("the aggregate is one subscription for the process", 1, aggregate)
        assertEquals("one collection of the rows per account", 1, rowsA)
    }
}
