package app.sterna.ui.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2078 the reader shows the body at the document's first committed frame (`onPageCommitVisible`), not at `onPageFinished`, which waits
 * for remote images. Network images are blocked from the load to that frame and opened there only when the user's setting allows them
 * (the request gate [shouldInterceptRequest] stays the authority); the height poll, its backstop and its failsafe still decide the
 * Reply/Forward bar; a view is pre-warmed into the pool once the list is up.
 *
 * Planted defect that turns it red (test/mutations-2078.json): images unblocked before the load (`images-unblocked-before-load`).
 */
class RevealOnCommit2078WiringTest {
    private val screen by lazy { File(root, "app/src/main/kotlin/app/sterna/ui/message/MessageScreen.kt").readText() }
    private val app by lazy { File(root, "app/src/main/kotlin/app/sterna/ui/SternaApp.kt").readText() }
    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    @Test fun `the body is revealed from the commit callback, the bar still from the height poll`() {
        val client = screen.substringAfter("private class BlockingWebViewClient")
        val commit = client.substringAfter("override fun onPageCommitVisible(").substringBefore("/** Images were blocked")
        assertTrue("the commit callback reports", "onCommitted()" in commit && "blankPending" in commit)
        assertTrue("the page's alpha follows the commit", "alpha(if (bodyReady || bodyShown) 1f else 0f)" in screen && "onCommitVisible = { bodyShown = true }" in screen)
        assertTrue("the bar is decided by bodyReady alone", "replyBarVisible(replyBarEnabled, bodyReady, showBar)" in screen)
        assertTrue("the height poll still reports", "is HeightPoll.Report -> onContentHeight(" in client && "wv.post { last = -1; maxSeen = 0; poll(30) }" in client)
        assertTrue("the failsafe still reveals", "delay(BODY_REVEAL_FAILSAFE_MS)" in screen)
    }

    @Test fun `images are blocked before the load and cleared only in the commit callback, only when remote is allowed`() {
        val update = screen.substringAfter("update = { frame ->").substringBefore("onRelease = { frame ->")
        val block = update.indexOf("CloudWeb.remoteImages(webView, false)")
        val load = update.indexOf("webView.loadDataWithBaseURL(")
        assertTrue("blocked, then loaded", block in 0 until load)
        assertTrue("the gate is marked", "webView.awaitingCommit = true" in update.substring(0, load))
        assertEquals("nothing else in the update lifts the block", 0, Regex("CloudWeb\\.remoteImages\\(webView, true\\)").findAll(update).count())
        assertTrue("the update's own remoteImages call waits for the commit", "if (!webView.awaitingCommit) CloudWeb.remoteImages(webView, !blockRemote)" in update)
        val client = screen.substringAfter("private class BlockingWebViewClient")
        val lift = client.substringAfter("private fun liftImageGate(").substringBefore("override fun onPageFinished")
        assertTrue("cleared only when the user allows remote images", "if (!blockRemote) CloudWeb.remoteImages(wv, true)" in lift && "wv.awaitingCommit = false" in lift)
        assertEquals("exactly one place clears it", 1, Regex("CloudWeb\\.remoteImages\\(wv, true\\)").findAll(client).count())
        assertTrue("a page that finishes without a commit does not keep images blocked", "(wv as? BodyWebView)?.let { liftImageGate(it) }" in client)
        assertTrue("a pooled view starts clean", "view.awaitingCommit = false" in screen.substringAfter("fun reset(view: BodyWebView) {"))
    }

    @Test fun `the request gate that decides which remote loads is untouched`() {
        val client = screen.substringAfter("private class BlockingWebViewClient")
        assertTrue("shouldInterceptRequest" in client && "InlineCid.respond(inlineRoot, inlineImages" in client)
    }

    @Test fun `one view is pre-warmed into the pool when the list is idle`() {
        assertTrue("fun prewarm(app: Context)" in screen && "if (pool.idleCount == 0) pool.release(pool.acquire(app.applicationContext))" in screen)
        assertTrue("internal fun prewarmReaderWebView(context: Context) = ReaderWebViews.prewarm(context)" in screen)
        assertTrue("the list's route asks for it at idle", "addIdleHandler" in app && "prewarmReaderWebView(prewarmContext)" in app)
        assertFalse("the pool is still bounded", "const val MAX_IDLE = 3" !in screen)
    }
}
