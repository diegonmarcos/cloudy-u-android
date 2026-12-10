package app.sterna.ui.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2075: the reader's first frame never waits on the keystore, the network or a sync. A cached message paints before the
 * credentials are resolved; an absent body is "Not downloaded yet" + queued, never a spinner. Parity: nothing the reader had
 * was removed (every state and every action of the page is still declared and wired).
 */
class ReaderFirstFrame2075Test {
    private val vm by lazy { src("ui/message/MessageViewModel.kt") }
    private val load by lazy { vm.substringAfter("fun load(emailId: String, accountId: String?, settled: Boolean) {").substringBefore("private fun watchQueuedBody(") }

    @Test fun `no keystore decrypt on Main before the first frame`() {
        val prologue = load.substringBefore("viewModelScope.launch {")
        assertFalse("credentials() decrypts the secret", "credentials()" in prologue)
        assertTrue("ownAddresses reads the account record only", "ownerAccount()?.username" in vm)
        val firstPaint = load.indexOf("_state.value = MessageState.Loaded(anchorDisplay(anchor))")
        val creds = load.indexOf("withContext(Dispatchers.IO) { credentials() } ?: error(", firstPaint)
        assertTrue("the first Loaded precedes the credentials", firstPaint in 0 until creds)
    }

    @Test fun `an absent body paints header plus not-downloaded and queues, before any network await`() {
        val quick = load.indexOf("if (localBody == null && !warm && !explicitRetry && localAccount != null) {")
        val openMessage = load.indexOf("repo.openMessage(")
        assertTrue(quick in 0 until openMessage)
        val block = load.substring(quick, openMessage)
        assertTrue("_bodyNotDownloaded.value = true" in block && "repo.queueBodyFetch(localAccount, emailId)" in block)
        assertTrue("watchQueuedBody(localAccount, emailId)" in block && "MessageState.Loaded(shown)" in block)
        assertTrue("only a user Retry takes the network path", "bodyRetry = true" in vm.substringAfter("fun retryBody()").substringBefore("fun loadFullMessage"))
    }

    @Test fun `no reader state or action was removed`() {
        for (s in listOf("data object Loading : MessageState", "data class Loaded", "data class Error")) {
            assertTrue("MessageState lost $s", s in vm.substringBefore("sealed interface HeadersState"))
        }
        for (f in listOf("val bodyNotDownloaded", "val fullBodyLoading", "fun retryBody()", "fun loadFullMessage()", "fun warmFromCache(", "private fun watchQueuedBody(", "fun loadMetadataHeaders()", "fun openAttachment(")) {
            assertTrue("MessageViewModel lost $f", f in vm)
        }
        val screen = src("ui/message/MessageScreen.kt")
        assertTrue("is MessageState.Loading -> LoadingRing(" in screen)
        assertTrue("onRetry = viewModel::retryBody" in screen && "onLoadFull = viewModel::loadFullMessage" in screen)
        assertEquals(1, Regex("repo\\.queueCoreFetch\\(credentials, emailId\\)").findAll(load).count())
    }

    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    private fun src(relative: String) = File(root, "app/src/main/kotlin/app/sterna/$relative").readText()
}
