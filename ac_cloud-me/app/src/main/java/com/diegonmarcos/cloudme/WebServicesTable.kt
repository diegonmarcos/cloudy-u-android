package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2174 The Web Services table of Connect: placed right after the Providers table, drawn with the same dense building blocks (a [DenseHeader] with its count and fold
 * arrow, one [DenseRow] per sign-in). A row: the domain or service as the title, the state (Active, Expired, Unreadable, None) as its tag, then the source, auth kind,
 * first seen, last used and expiry on its line; a tap opens the full note under it (the exact reason of an unreadable store). Rows held from earlier scans show at once,
 * expired ones included, then the live scan replaces them.
 */
@Composable
fun WebServicesTable(tick: Int) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    var rows by remember { mutableStateOf<List<WebServices.Row>?>(null) }
    var open by rememberSaveable { mutableStateOf(true) }
    val shown = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(tick) {
        if (rows == null) rows = withContext(Dispatchers.IO) { runCatching { WebServicesScan.cached(ctx) }.getOrDefault(emptyList()) }
        rows = withContext(Dispatchers.IO) { runCatching { WebServicesScan.scan(ctx) }.getOrNull() } ?: rows
    }
    val list = rows
    Column(Modifier.fillMaxWidth().testTag("me:connect:webservices").padding(top = 6.dp)) {
        DenseHeader("Web Services · browser and web sign-ins", list?.count { it.state == WebServices.State.ACTIVE || it.state == WebServices.State.EXPIRED },
            "me:connect:webservices:head", open = open, onToggle = { open = !open })
        if (open) {
            if (list == null) Text("scanning the browsers, accounts and OAuth grants this phone lets Cloud Me read", color = p.textSecondary, fontSize = 11.sp)
            list?.forEachIndexed { i, r ->
                val tag = "me:connect:web:$i"
                DenseRow(r.domain, WebServices.line(r), webStateDot(r.state), tag, label = r.state.word, onOpen = { shown[r.key] = !(shown[r.key] ?: false) })
                if (shown[r.key] == true) Text(
                    (if (r.note.isNotBlank()) r.note + " · " else "") + r.source + " · " + r.kind + " · first seen " + WebServices.day(r.firstSeen) + " · last used " + WebServices.day(r.lastUsed) +
                        " · expiry " + (if (r.expiry == null) "none (session)" else WebServices.day(r.expiry)) + " · " + r.state.word,
                    color = p.textSecondary, fontSize = 10.5.sp, modifier = Modifier.padding(start = 14.dp, bottom = 3.dp).testTag("$tag:detail"))
            }
        }
    }
}

internal fun webStateDot(s: WebServices.State): KitState = when (s) {
    WebServices.State.ACTIVE -> KitState.OK
    WebServices.State.EXPIRED -> KitState.WARN
    WebServices.State.UNREADABLE -> KitState.BAD
    WebServices.State.NONE -> KitState.IDLE
}
