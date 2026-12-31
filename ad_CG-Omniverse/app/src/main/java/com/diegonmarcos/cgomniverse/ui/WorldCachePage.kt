package com.diegonmarcos.cgomniverse.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.R
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitOutlinedButton
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2510 Configs > Offline: what each world holds on this device, and Clear. */
@Composable
internal fun WorldCachePage() {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf(emptyList<Pair<String, Long>>()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        rows = withContext(Dispatchers.IO) { Pinned.store(ctx).let { s -> s.worlds().map { it to s.bytes(it) } } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.world_cache_total, Formatter.formatShortFileSize(ctx, rows.sumOf { it.second })), color = LocalKitPalette.current.textPrimary)
        rows.forEach { (id, bytes) ->
            KitCard(Modifier.testTag("world-cache-$id")) {
                KitSettingsRow(
                    title = id,
                    subtitle = Formatter.formatShortFileSize(ctx, bytes),
                    trailing = {
                        KitOutlinedButton(onClick = {
                            Pinned.store(ctx).clear(id)
                            ctx.getSharedPreferences("worlds", Context.MODE_PRIVATE).edit().remove("offline.$id").apply()
                            tick++
                        }) { Text(stringResource(R.string.world_cache_clear)) }
                    },
                )
            }
        }
    }
}
