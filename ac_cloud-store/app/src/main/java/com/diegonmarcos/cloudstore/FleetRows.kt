package com.diegonmarcos.cloudstore

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.appstore.FleetBearer
import com.diegonmarcos.superapp.appstore.StoreDensity
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import com.diegonmarcos.superapp.shellclient.ShellClient
import com.diegonmarcos.superapp.shellclient.ShellStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2318 Configs > General, above the fleet's shared General page: the two rows that left with the Sources and ADB Shell
 * sections (#2271). Fleet access is the token entry; Shell broker is the status of Cloud C3 Webserver's shell and its arm flow.
 */
object FleetRows {
    const val ACCESS_TAG = "fleet-access-row"
    const val GH_TOKEN_TAG = "fleet-access-gh-token"
    const val BEARER_TAG = "fleet-access-bearer"
    const val SHELL_TAG = "shell-broker-row"
}

/** The single fleet GitHub token (GH_TOKEN_REPO) typed on this phone, encrypted; sent to api.github.com only (libs:appstore GhActions). */
class GhTokenRepo(context: Context) {
    private val sp = try {
        SafeEncryptedPrefs.prefs(context.applicationContext, "store_fleet_bearer")
    } catch (_: Throwable) {
        context.applicationContext.getSharedPreferences("store_fleet_bearer_fallback", Context.MODE_PRIVATE)
    }
    var token: String
        get() = sp.getString(KEY, "") ?: ""
        set(v) { sp.edit().putString(KEY, v.trim()).apply() }

    private companion object { const val KEY = "gh_token_repo" }
}

@Composable
private fun TokenField(label: String, value: String, tag: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = StoreDensity.T_CAPTION.sp) },
        textStyle = TextStyle(fontSize = StoreDensity.T_BODY.sp),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = modifier.testTag(tag),
    )
}

@Composable
fun FleetAccessRow() {
    val ctx = LocalContext.current
    val own = remember { FleetBearer.Own(ctx) }
    val gh = remember { GhTokenRepo(ctx) }
    var token by remember { mutableStateOf(own.token) }
    var ghToken by remember { mutableStateOf(gh.token) }
    var source by remember { mutableStateOf(FleetBearer.source(ctx)) }
    Column(Modifier.fillMaxWidth().testTag(FleetRows.ACCESS_TAG)) {
        Head("Fleet access")
        Note(when (source) {
            FleetBearer.Source.ACCOUNT -> "Supplied by Cloud Account; the entry below is not used."
            FleetBearer.Source.SUPERAPP -> "Supplied by Cloud SuperApp; the entry below is not used."
            FleetBearer.Source.OWN -> "Using the token entered below."
            FleetBearer.Source.NONE -> "No token: the Commits and CI/CD feeds read their public sources."
        })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(StoreDensity.dpValue(StoreDensity.S8).dp)) {
            TokenField("Bearer token", token, FleetRows.BEARER_TAG, Modifier.weight(1f)) { token = it; own.token = it; source = FleetBearer.source(ctx) }
            TokenField("GH_TOKEN_REPO", ghToken, FleetRows.GH_TOKEN_TAG, Modifier.weight(1f)) { ghToken = it; gh.token = it }
        }
    }
}

/** The shell the Store installs through is the broker's, not a channel of its own: its state and its arm flow. */
@Composable
fun ShellBrokerRow() {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf<ShellStatus?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) { status = withContext(Dispatchers.IO) { ShellClient.status(ctx) } }
    Column(Modifier.fillMaxWidth().testTag(FleetRows.SHELL_TAG)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Head("Shell broker") }
            TextButton(onClick = { ShellClient.openArmPage(ctx); tick++ }, modifier = Modifier.testTag(ShellBrokerPage.ARM_TAG)) { Text("Arm in Cloud C3 Webserver") }
            TextButton(onClick = { tick++ }) { Text("Re-check") }
        }
        ShellBrokerPage.lines(status).forEach { Note(it) }
        Note("Silent installs and the self-update run through the ADB shell of Cloud C3 Webserver (the APK is streamed over its stdin door), under this app's own allowlist entry. The broker never keeps a connection open between calls.")
    }
}
