package app.sterna.core.data.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2076 the drawer's folder list is served from the offline store, with zero network. Room cannot run on the JVM here, so the
 * pure builder ([FolderListFallback]) is executed and the repository's wiring is a source lint on the shipped file.
 *
 * Mutations that turn it red: `FolderListFallback.rows` returning emptyList (the first two tests); deleting the `.onStart`
 * seed from `observeMailboxes`, the `replaceAll` after `getMailboxes` in `syncMailCoreSerial`, or the seed after `core.sync`
 * in `coreInbox` (the lint tests); the seed using `replaceAll` instead of `upsertAll` (it could purge a real list).
 */
class FolderListOffline2076Test {
    private fun count(name: String?, role: String?, total: Int = 5, unread: Int = 2) =
        CoreMailboxCount(local = 1, primaryLocal = 1, unread = 0, serverTotal = total, complete = true, gapsFound = 0, name = name, role = role, serverUnread = unread)

    @Test fun `a store that knows folders yields a non-empty offline drawer list with names and roles`() {
        val rows = FolderListFallback.rows(
            "acc", mapOf("m1" to count("Inbox", "inbox"), "m2" to count("Receipts", null), "m3" to count("Sent", "sent")), emptyList(),
        )
        assertEquals(setOf("m1", "m2", "m3"), rows.map { it.id }.toSet())
        assertTrue(rows.all { it.accountId == "acc" })
        assertEquals("Inbox", rows.first { it.id == "m1" }.name)
        assertEquals("inbox", rows.first { it.id == "m1" }.role)
        assertEquals(2, rows.first { it.id == "m2" }.unreadEmails)
        assertTrue("roles sort ahead of user folders", rows.first { it.id == "m1" }.sortOrder < rows.first { it.id == "m2" }.sortOrder)
    }

    @Test fun `cached emails naming a mailbox the core does not know still yield a row`() {
        val rows = FolderListFallback.rows("acc", mapOf("m1" to count("Inbox", "inbox")), listOf("m1", "m9", "m9", ""))
        assertEquals(listOf("m1", "m9"), rows.map { it.id })
    }

    @Test fun `nothing known yields nothing`() {
        assertTrue(FolderListFallback.rows("acc", emptyMap(), emptyList()).isEmpty())
    }

    private val repo: List<String> by lazy {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        val rel = "core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt"
        var found: File? = null
        while (dir != null && found == null) {
            found = listOf(File(dir, rel), File(dir, rel.removePrefix("core/data/"))).firstOrNull { it.isFile }
            dir = dir.parentFile
        }
        found!!.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") }
    }

    @Test fun `observing the folder list seeds it from the store before the first emission`() {
        // #2078 the seed moved into the shared directory: it is handed to it once and runs before the directory's first emission.
        assertEquals(1, repo.count { it == "seed = { account -> seedMailboxesFromStore(account) }," })
        val rel = "core/data/src/main/kotlin/app/sterna/core/data/mail/MailboxDirectory.kt"
        var dir: java.io.File? = java.io.File("").absoluteFile
        var file: java.io.File? = null
        while (dir != null && file == null) {
            file = listOf(java.io.File(dir, rel), java.io.File(dir, rel.removePrefix("core/data/"))).firstOrNull { it.isFile }
            dir = dir.parentFile
        }
        val directory = file!!.readLines().map { it.trim() }
        assertEquals(1, directory.count { it.startsWith(".onStart { try { seed(accountId) }") })
    }

    @Test fun `the seed fills only an empty list, by upsert, with no network`() {
        val start = repo.indexOfFirst { it.startsWith("suspend fun seedMailboxesFromStore(") }
        val body = repo.drop(start).takeWhile { !it.startsWith("fun observeMailboxes(") }.joinToString("\n")
        assertTrue(body.contains("mailboxDao.idsForAccount(accountId).isNotEmpty()"))
        assertTrue(body.contains("mailboxDao.upsertAll(rows)"))
        assertTrue(!body.contains("replaceAll") && !body.contains("client.") && !body.contains("connect("))
    }

    @Test fun `every core sync path persists the folder list`() {
        val worker = repo.drop(repo.indexOfFirst { it.startsWith("private suspend fun syncMailCoreSerial(") })
        val getAt = worker.indexOfFirst { it.contains("client.getMailboxes(") }
        val writeAt = worker.indexOfFirst { it == "mailboxDao.replaceAll(credentials.id, mailboxes.map { it.toEntity(credentials.id) })" }
        val syncAt = worker.indexOfFirst { it.startsWith("val report = core.sync(") }
        assertTrue("the list is written after it is read and before the long pass", getAt in 0 until writeAt && writeAt < syncAt)
        val inbox = repo.drop(repo.indexOfFirst { it.startsWith("private suspend fun coreInbox(") })
        val coreSync = inbox.indexOfFirst { it.startsWith("core.sync(") }
        val seed = inbox.indexOfFirst { it.startsWith("seedMailboxesFromStore(localAccountId)") }
        assertTrue("coreInbox seeds Room right after the core pass", coreSync in 0 until seed)
    }
}
