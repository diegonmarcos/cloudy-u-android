package app.sterna.ui.message

import app.sterna.core.data.mail.MessageUnavailableException
import app.sterna.core.data.mail.NetworkOnOpenPathException
import app.sterna.core.data.mail.SignInRequiredException
import app.sterna.core.jmap.model.Email
import app.sterna.core.jmap.model.EmailBodyValue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2064 step 8 (design B.7.4): the reader's "not downloaded yet" state, "Load full message" and the attachment queued
 * for later. A message whose header is on the phone and whose body no link could bring is shown with its header and
 * preview and queued, never an error page; a refused sign-in or a message gone from the server keep their error.
 *
 * Planted defects that turn it red (test/mutations-2064.json): a transport failure read as a real error
 * (`miss-is-error`); a cut body never offered whole (`cut-never-offered`).
 */
class ReaderBodyState2064Test {
    @Test fun `only a missing link waits for one`() {
        assertTrue(ReaderBodyState.waitsForLink(java.net.UnknownHostException("stalwart")))
        assertTrue(ReaderBodyState.waitsForLink(java.net.SocketTimeoutException("read")))
        assertTrue("wrapped anywhere in the cause chain", ReaderBodyState.waitsForLink(IllegalStateException("sync", java.net.ConnectException("refused"))))
        assertFalse("a refused sign-in is not a link problem", ReaderBodyState.waitsForLink(SignInRequiredException(java.io.IOException("401"))))
        assertFalse("a message gone from the server", ReaderBodyState.waitsForLink(MessageUnavailableException("gone", java.io.IOException("404"))))
        assertFalse("the open path's own tripwire", ReaderBodyState.waitsForLink(NetworkOnOpenPathException("connect")))
        assertFalse(ReaderBodyState.waitsForLink(IllegalStateException("no saved account")))
    }

    @Test fun `a body value cut to the link's cap is offered whole`() {
        val cut = Email(id = "m", bodyValues = mapOf("1" to EmailBodyValue("Hello", isTruncated = true)))
        val whole = Email(id = "m", bodyValues = mapOf("1" to EmailBodyValue("Hello")))
        assertTrue(ReaderBodyState.isCut(cut))
        assertFalse(ReaderBodyState.isCut(whole))
        assertFalse(ReaderBodyState.isCut(Email(id = "m")))
    }

    @Test fun `the reader queues a body and an attachment it could not bring, and draws both states`() {
        val vm = src("ui/message/MessageViewModel.kt")
        val load = vm.substringAfter("fun load(emailId: String, accountId: String?, settled: Boolean) {").substringBefore("private fun watchQueuedBody(")
        val miss = load.indexOf("if (listEmail != null && ReaderBodyState.waitsForLink(t)) {")
        val error = load.lastIndexOf("_state.value = MessageState.Error(")
        assertTrue("the Miss is decided before the error page", miss in 0 until error)
        assertTrue("the body is queued", "repo.queueBodyFetch(acc, emailId)" in load)
        assertTrue("the page re-opens when the queue brought it", "watchQueuedBody(acc, emailId)" in load)
        assertTrue("a cut body is remembered", "_bodyCut.value = ReaderBodyState.isCut(anchor)" in load)
        val open = vm.substringAfter("fun openAttachment(part: EmailBodyPart, ownerId: String) {").substringBefore("fun scanAttachment(")
        assertTrue("an attachment with no link is queued", "repo.queueAttachmentFetch(owner, emailId, part)" in open)
        val screen = src("ui/message/MessageScreen.kt")
        assertTrue("onRetry = viewModel::retryBody" in screen && "onLoadFull = viewModel::loadFullMessage" in screen)
        val worker = src("mail/PendingOpsWorker.kt")
        assertTrue("the pending-ops job drains the fetch queue", "container.mailRepository.drainFetchQueue(credentials)" in worker)
    }

    @Test fun `every reader string ships in every language`() {
        val keys = listOf("reader_body_not_downloaded", "reader_load_full_message", "reader_body_cut", "reader_full_message_failed", "reader_attachment_queued")
        val res = File(root, "app/src/main/res")
        val dirs = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").isFile }!!
        assertTrue(dirs.size >= 9)
        for (d in dirs) {
            val xml = File(d, "strings.xml").readText()
            for (k in keys) assertTrue("${d.name} lacks $k", "name=\"$k\"" in xml)
        }
    }

    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    private fun src(relative: String) = File(root, "app/src/main/kotlin/app/sterna/$relative").readText()
}
