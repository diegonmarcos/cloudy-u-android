package com.diegonmarcos.fleet.terminalweb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The terminal itself is not in the browser yet: said plainly, with what it needs. */
@Composable
fun TerminalPage() {
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text("Needs the phone", style = MaterialTheme.typography.headlineSmall)
        Text(
            "This terminal runs a Linux userland (the Termux packages and a Debian rootfs) over the phone's own processes and PTY. A browser has neither: use the Android app.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
