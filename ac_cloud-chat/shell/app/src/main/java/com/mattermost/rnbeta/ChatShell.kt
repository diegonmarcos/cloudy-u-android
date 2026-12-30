package com.mattermost.rnbeta

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.themebg.ThemeBackground

const val PAGE_CHAT = "chat"
const val PAGE_CONFIGS = "configs"

/** "configs" is the app's own page under Settings > Apps Configs, so Home does not list it. */
private val SECTIONS = listOf(NavSection(PAGE_CHAT, "Chat", "chat"), NavSection(PAGE_CONFIGS, "Configs", "configs"))

/**
 * #2484 the fleet's shared first row (Url | Home AI Settings), Home grid and inline Settings around the web client's WebView.
 * The WebView stays composed under Configs, so its session is never re-attached; while [locked] only the lock screen is up.
 */
@Composable
fun ChatShell(
    section: String,
    onSection: (String) -> Unit,
    locked: Boolean,
    onUnlock: () -> Unit,
    configs: @Composable () -> Unit,
    client: @Composable () -> Unit,
) {
    val c = ThemeBackground.colors(true)
    val current = SECTIONS.firstOrNull { it.id == section } ?: SECTIONS.first()
    Box(
        Modifier.fillMaxSize().background(c.bottom)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)),
    ) {
        NavBarTopFirstRowScaffold(
            title = current.label,
            hierarchy = titleHierarchy(current, null),
            onNavigate = { onSection(it.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { onSection(PAGE_CONFIGS) },
            sections = SECTIONS,
            bottomPages = SECTIONS.filter { it.id != PAGE_CONFIGS },
            defaultSection = PAGE_CHAT,
            dark = true,
        ) {
            Box(Modifier.fillMaxSize()) {
                client()
                if (current.id == PAGE_CONFIGS) {
                    Box(Modifier.fillMaxSize().background(c.bottom).pointerInput(Unit) { detectTapGestures { } }) { configs() }
                }
            }
        }
        if (locked) {
            Box(Modifier.fillMaxSize().background(Color(0xFF1A1D21)).clickable(onClick = onUnlock), Alignment.Center) {
                Text("Cloud Chat is locked\n\nTap to unlock", color = Color.White)
            }
        }
    }
}

/** #2484 Settings > Apps Configs: the servers (the native list) and the biometric lock. */
@Composable
fun ChatConfigs(active: Server, url: String, servers: List<Server>, lock: Boolean, onServers: () -> Unit, onLock: (Boolean) -> Unit) {
    val c = ThemeBackground.colors(true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Servers", color = c.ink)
        servers.forEach {
            val mark = if (it.id == active.id) " (in use: ${active.routeOf(url)})" else ""
            Text("${it.name}$mark\n${it.urls().joinToString(", ") { u -> u.substringAfter("://") }}", color = c.ink)
        }
        Button(onClick = onServers) { Text("Choose, edit or add a server") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Biometric lock", Modifier.weight(1f), color = c.ink)
            Switch(checked = lock, onCheckedChange = onLock)
        }
    }
}
