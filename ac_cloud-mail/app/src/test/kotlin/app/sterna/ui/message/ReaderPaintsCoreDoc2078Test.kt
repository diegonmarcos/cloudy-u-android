package app.sterna.ui.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2078 a message missing from Room whose stored document the core holds is painted at once (the document, `Loaded`, a body, no
 * "Not downloaded yet", no wait on the queue), the body queues first and replaces the message in place; "Not downloaded yet" is left for
 * a message neither store holds. And the tag chips' membership set is in the state before the first paint of every branch.
 *
 * Planted defects that turn it red (test/mutations-2078.json): the old branch order restored, so a stored document is ignored while the
 * body is queued (`reader-ignores-core-doc`); the snapshot's memberships not assigned (`reader-memberships-dropped`).
 */
class ReaderPaintsCoreDoc2078Test {
    private val vm by lazy { src("ui/message/MessageViewModel.kt") }
    private val load by lazy { vm.substringAfter("fun load(emailId: String, accountId: String?, settled: Boolean) {").substringBefore("private fun watchQueuedBody(") }

    @Test fun `a stored core document is painted before the not-downloaded branch, with a body and no placeholder`() {
        val quick = load.indexOf("if (localBody == null && !warm && !explicitRetry && localAccount != null) {")
        assertTrue(quick > 0)
        val coreBranch = load.indexOf("if (storedDoc != null && listEmail != null) {", quick)
        val notDownloaded = load.indexOf("_bodyNotDownloaded.value = true", quick)
        assertTrue("the core branch is the first choice, inside the quick block", coreBranch in quick until notDownloaded)
        val block = load.substring(coreBranch, notDownloaded)
        assertTrue("a Loaded state with the body", "MessageState.Loaded(shown)" in block && "body = shown" in block)
        assertTrue("no placeholder", "_bodyNotDownloaded.value = false" in block && "_bodyNotDownloaded.value = true" !in block)
        assertTrue("the body queues FIRST", "repo.queueBodyFetch(localAccount, emailId, priority = app.sterna.core.data.db.FetchQueueEntity.PRIORITY_OPEN)" in block)
        assertTrue("and replaces the message in place, never a reload", "upgradeWhenBodyLands(localAccount, emailId)" in block && "return@launch" in block)
        assertTrue("the same document is the one painted: the core document is already set", "if (storedDoc != null) _coreDoc.value = storedDoc" in load)
    }

    @Test fun `the placeholder still shows when neither store holds the message, and keeps its queue and watch`() {
        val quick = load.indexOf("if (localBody == null && !warm && !explicitRetry && localAccount != null) {")
        val after = load.substring(load.indexOf("_bodyNotDownloaded.value = true", quick), load.indexOf("repo.openMessage("))
        assertTrue("repo.queueBodyFetch(localAccount, emailId)" in after && "watchQueuedBody(localAccount, emailId)" in after)
    }

    @Test fun `the body that lands replaces the message in place and keeps every field the open reads`() {
        val up = vm.substringAfter("private fun upgradeWhenBodyLands(").substringBefore("/** #2064 step 8: the queued body arrived")
        for (needle in listOf("_state.value = MessageState.Loaded(shown)", "_messages.value = listOf(ThreadMessage(", "inlineImages = hit.body.inlineImages",
            "_bodyCut.value = ReaderBodyState.isCut(anchor)", "_unsubscribe.value =", "loadCalendarFor(")) assertTrue("the upgrade lost: $needle", needle in up)
        assertTrue("it must not flash an Error: it never calls retryBody", "retryBody()" !in up && "MessageState.Error" !in up)
    }

    @Test fun `the tag chips' memberships are set from the snapshot before any first paint of any branch`() {
        val launch = load.substringAfter("viewModelScope.launch {")
        val assign = launch.indexOf("snapshot?.memberships?.let { _mailboxIds.value = it }")
        assertTrue("the snapshot's memberships are assigned", assign > 0)
        val firstPaint = Regex("_state\\.value = MessageState\\.Loaded\\(").find(launch)!!.range.first
        assertTrue("before the first Loaded of the launch (the hit, the core-document and the not-downloaded branches all come after)", assign < firstPaint)
        assertEquals("the assignment is one line, not a conditional on a branch", 1, Regex("snapshot\\?\\.memberships").findAll(launch).count())
    }

    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    private fun src(relative: String) = File(root, "app/src/main/kotlin/app/sterna/$relative").readText()
}
