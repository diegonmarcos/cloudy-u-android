package com.diegonmarcos.cloudme

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/**
 * #2467 the phone side of [HeritageScreen], the Health and DD import path: a JSON file picked from the private repo
 * (cloud-me-pvt-data profiles/heritage.data.json) is kept in this app's own store and nowhere else.
 */
@Composable
fun HeritagePage(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var incoming by remember { mutableStateOf<HeritageIncoming?>(null) }
    var toEditor by rememberSaveable { mutableStateOf(false) }
    var outgoing by rememberSaveable { mutableStateOf("") }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) incoming = HeritageIncoming(runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull(), toEditor)
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(outgoing) } }
    }
    HeritageScreen(
        stored = { ProfileStore.load(ctx, ProfileStore.HERITAGE)?.toString() },
        save = { ProfileStore.save(ctx, ProfileStore.HERITAGE, org.json.JSONObject(it)) },
        pick = { toEditor = it; open.launch(arrayOf("application/json", "text/plain", "*/*")) },
        export = { outgoing = it; create.launch("family-tree.json") },
        incoming = incoming,
        modifier = modifier,
    )
}
