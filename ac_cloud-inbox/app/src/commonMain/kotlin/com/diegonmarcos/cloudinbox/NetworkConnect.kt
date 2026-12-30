package com.diegonmarcos.cloudinbox

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import kotlinx.coroutines.launch

/*
 * The one place a chat account is connected. The fleet's servers are never given a password here: a fleet sign-in belongs to
 * Cloud Me (MatrixSession.kt). Only a server other than the fleet's takes its own credential.
 */

/** True for the fleet's own server of this account: no credential is ever asked for it. */
fun isFleetServer(server: String, fleet: String): Boolean {
    fun host(url: String) = url.trim().substringAfter("://").substringBefore('/').substringBefore(':').lowercase().trimEnd('.')
    return host(server) == host(fleet) || host(server).endsWith("." + host(fleet).substringAfter('.'))
}

@Composable
internal fun NetworkConnect(model: Inbox, n: Network, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val openCloudMe = rememberAccountLauncher()
    val fleet = if (n.id == "matrix") MATRIX_SERVER else MATTERMOST_SERVER
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val external = server.isNotBlank() && !isFleetServer(server, fleet)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(n.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (n.id == "matrix" && model.signIn != null) {
                    Text("Fleet account: sign in through Cloud Me (Connect > Matrix), then come back here.")
                    TextButton({ if (model.signInMatrix()) onClose() }) { Text("Sign in") }
                } else {
                    Text("Fleet account: connect via Cloud Me.")
                    TextButton(openCloudMe) { Text("Open Cloud Me") }
                }
                Text("Another server:")
                OutlinedTextField(server, { server = it }, label = { Text("Server address") }, singleLine = true)
                if (external) {
                    OutlinedTextField(user, { user = it }, label = { Text(if (n.id == "matrix") "User" else "User (empty for an access token)") }, singleLine = true)
                    OutlinedTextField(
                        secret, { secret = it }, label = { Text(if (n.id == "matrix") "Password" else "Password or access token") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    )
                }
                if (model.problem.isNotEmpty()) Text(model.problem, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (external) {
                TextButton({
                    scope.launch {
                        val url = if ("://" in server) server.trim() else "https://" + server.trim()
                        val ok = if (n.id == "matrix") model.connectMatrix(url, user, secret) else model.connectMattermost(url, user, secret)
                        if (ok) onClose()
                    }
                }) { Text("Connect") }
            }
        },
        dismissButton = { TextButton(onClose) { Text("Close") } },
    )
}
