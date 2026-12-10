package app.sterna.ui.inbox

import app.sterna.ui.ParityBaseline2077
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2077 parity: the local-first rewrite removed nothing. Every function the list screen, its ViewModel and the repository declared
 * before it (and every string the list screen used: the drawer's rows, banners, actions) is still declared. The baseline is
 * [ParityBaseline2077], generated from main before the change.
 */
class LocalFirstParity2077Test {
    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    private fun text(rel: String) = File(root, rel).readText()
    private fun funs(t: String) = Regex("""\bfun\s+(?:<[^>]+>\s+)?(?:[A-Za-z0-9_.]+\.)?([A-Za-z0-9_]+)\(""").findAll(t).map { it.groupValues[1] }.toSet()
    private fun strings(t: String) = Regex("""R\.string\.([a-z0-9_]+)""").findAll(t).map { it.groupValues[1] }.toSet()

    private fun missing(baseline: List<String>, current: Set<String>) = baseline.filter { it.isNotBlank() && it !in current }

    private val screen = "app/src/main/kotlin/app/sterna/ui/inbox/InboxScreen.kt"
    private val vm = "app/src/main/kotlin/app/sterna/ui/inbox/InboxViewModel.kt"
    private val repo = "core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt"

    @Test fun `the list screen keeps every function and every string it had`() {
        assertEquals(emptyList<String>(), missing(ParityBaseline2077.INBOX_SCREEN_FUNS, funs(text(screen))))
        assertEquals(emptyList<String>(), missing(ParityBaseline2077.INBOX_SCREEN_STRINGS, strings(text(screen))))
    }

    @Test fun `the list ViewModel keeps every function it had`() {
        assertEquals(emptyList<String>(), missing(ParityBaseline2077.INBOX_VM_FUNS, funs(text(vm))))
    }

    @Test fun `the repository keeps every function it had`() {
        assertEquals(emptyList<String>(), missing(ParityBaseline2077.MAIL_REPO_FUNS, funs(text(repo))))
    }

    @Test fun `the drawer still offers Settings, Home, Starred, Assigned and New folder beside the new Sync row`() {
        val s = text(screen)
        for (r in listOf("inbox_settings", "inbox_new_folder", "inbox_sync")) assertTrue("string $r", "R.string.$r" in s)
        for (c in listOf("onOpenSettings()", "onOpenHome", "onOpenStarred", "onOpenAssigned", "onOpenSync()")) assertTrue(c, c in s)
    }

    @Test fun `mutation - a removed function is caught`() {
        val cut = text(vm).replace("fun toggleThreadExpanded(", "fun toggleThreadExpandedX(")
        assertTrue("toggleThreadExpanded" in missing(ParityBaseline2077.INBOX_VM_FUNS, funs(cut)))
        val cutStr = text(screen).replace("R.string.inbox_settings", "R.string.inbox_syncX")
        assertTrue("inbox_settings" in missing(ParityBaseline2077.INBOX_SCREEN_STRINGS, strings(cutStr)))
    }

    @Test fun `the baseline is real and not empty`() {
        assertTrue(ParityBaseline2077.INBOX_VM_FUNS.size > 100 && ParityBaseline2077.MAIL_REPO_FUNS.size > 300 && ParityBaseline2077.INBOX_SCREEN_STRINGS.size > 50)
    }
}
