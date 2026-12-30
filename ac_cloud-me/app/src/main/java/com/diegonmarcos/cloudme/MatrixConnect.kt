package com.diegonmarcos.cloudme

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.fleetendpoints.SignInContract
import com.diegonmarcos.superapp.profile.MatrixOAuthSessions
import com.diegonmarcos.superapp.profile.SignInOwner
import com.diegonmarcos.superapp.uikit.KitState
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** #2498 the Matrix row of the Connect page: signs the fleet Matrix account in; Cloud Inbox takes the session over the account door. */
@Composable
internal fun MatrixRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var line by remember { mutableStateOf(MatrixOAuthSessions.line()) }
    LaunchedEffect(Unit) {
        while (true) {
            line = MatrixOAuthSessions.line()
            delay(1_000)
        }
    }
    val signIn: () -> Unit = {
        scope.launch {
            line = "asking the Matrix server"
            withContext(Dispatchers.IO) { MatrixOAuthSessions.start(ctx, BuildConfig.MATRIX_SERVER_URL) }
                .mapCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                .onFailure { Toast.makeText(ctx, "Matrix: " + (it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show() }
            line = MatrixOAuthSessions.line()
        }
    }
    DenseRow(
        "Matrix", line, if (MatrixOAuthSessions.waiting()) KitState.OK else KitState.IDLE, "me:connect:matrix",
        action = "Sign in", onAction = signIn,
    )
}

/** #2498 the redirect of the Matrix sign-in: redeems the code, then shows the Connect page with what happened. */
class MatrixRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val answer = intent?.data?.toString().orEmpty()
        val app = applicationContext
        thread {
            MatrixOAuthSessions.finish(answer).onFailure { e ->
                runOnUiThread { Toast.makeText(app, "Matrix: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show() }
            }
        }
        startActivity(SignInOwner.ownerIntent(SignInContract.OWNER_PAGE_PROVIDERS))
        finish()
    }
}
