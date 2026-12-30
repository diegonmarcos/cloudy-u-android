package com.diegonmarcos.cloudinbox

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CompletableDeferred

private const val URL_SAFE = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

/** The browser end of a sign-in: the page is opened outside the app, and MainActivity hands the redirect back. */
class BrowserSignIn(private val context: Context) : SignInDoor {
    override val redirect = context.packageName + ":/oauth"
    override val clientUri = BuildConfig.OAUTH_CLIENT_URI

    override fun random(): String = Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, URL_SAFE)

    override fun challenge(verifier: String): String =
        Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()), URL_SAFE)

    override suspend fun authorize(url: String): String? {
        waiting?.complete(null)
        val answer = CompletableDeferred<String?>()
        waiting = answer
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return answer.await()
    }

    companion object {
        @Volatile private var waiting: CompletableDeferred<String?>? = null

        /** A VIEW intent on this app's own scheme ends the sign-in that waits for it. */
        fun deliver(intent: Intent?) {
            val data = intent?.data ?: return
            if (intent.action == Intent.ACTION_VIEW && data.path == "/oauth") waiting?.complete(data.toString())
        }
    }
}
