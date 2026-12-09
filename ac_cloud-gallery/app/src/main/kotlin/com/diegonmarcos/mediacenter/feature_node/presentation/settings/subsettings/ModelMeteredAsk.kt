package com.diegonmarcos.mediacenter.feature_node.presentation.settings.subsettings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.diegonmarcos.mediacenter.R
import com.diegonmarcos.superapp.core.BackgroundNet

/**
 * #2029 (audit B4, left open by #2039): an on-device model is a large download (tens of MB) the user starts. On unmetered
 * Wi-Fi it starts at once, as before. On a metered network, or when the network cannot be read, the user is asked first:
 * Download now (this network), Wait for Wi-Fi (queued with an unmetered constraint, it starts by itself on Wi-Fi), or Cancel.
 */
object ModelMeteredAsk {
    fun mustAsk(net: BackgroundNet.Net): Boolean = net != BackgroundNet.Net.UNMETERED
}

/** The prompt, drawn by every screen that offers a model download (AI models manager, setup). */
@Composable
fun ModelMeteredDialog(viewModel: SmartFeaturesViewModel) {
    val group by viewModel.meteredAsk.collectAsStateWithLifecycle()
    if (group == null) return
    AlertDialog(
        modifier = Modifier.testTag("gallery:model-metered-ask"),
        onDismissRequest = { viewModel.dismissMetered() },
        title = { Text(stringResource(R.string.model_metered_title)) },
        text = { Text(stringResource(R.string.model_metered_text)) },
        confirmButton = { TextButton(onClick = { viewModel.answerMetered(onMobileData = true) }) { Text(stringResource(R.string.model_metered_now)) } },
        dismissButton = {
            TextButton(onClick = { viewModel.answerMetered(onMobileData = false) }) { Text(stringResource(R.string.model_metered_wifi)) }
            TextButton(onClick = { viewModel.dismissMetered() }) { Text(stringResource(R.string.model_metered_cancel)) }
        },
    )
}
