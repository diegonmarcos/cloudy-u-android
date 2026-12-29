package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * #2461 The generic Default configs pages (Privacy & security, Update, Health, Storage, Backup & restore, Data export). Every value is
 * read from the app's declaration or the device; one with no source says "not available" and why.
 */
@Composable
public fun FleetDefaultPage(id: String, dark: Boolean, decl: FleetConfigsDecl = FleetConfigs.current) {
    val c = ThemeBackground.colors(dark)
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("fleetcfg_default_" + id).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (id) {
            "privacy" -> PrivacyPage(decl, c, tick)
            "update" -> SectionCard("Update", sectionIcon(FleetConfigs.UPDATE_SECTION), c) {
                KeyValue("Channel", decl.update.repo + " @ " + decl.update.tag, c)
                UpdateSection(decl, c)
            }
            "health" -> HealthPage(decl, c)
            "storage" -> StoragePage(decl, c, tick)
            "backup" -> BackupPage(decl, c)
            "export" -> SectionCard("Data export", sectionIcon("storage"), c) {
                Body("Not available: this build does not link libs:fleetconfigs-xray, which writes the app's data as a file.", c)
            }
        }
    }
}

@Composable
private fun PrivacyPage(decl: FleetConfigsDecl, c: ThemeColors, tick: Int) {
    SectionCard("What it does with data", sectionIcon("perms"), c) {
        Body(decl.about.privacy.ifBlank { "Not available: the app declares no privacy text." }, c)
    }
    SectionCard("Permissions declared", sectionIcon("perms"), c) {
        if (decl.about.perms.isEmpty()) Body("None declared.", c)
        decl.about.perms.forEach { KeyValue(it.label.ifBlank { it.id }, it.why, c) }
    }
    SectionCard("Permissions now", sectionIcon("perms"), c) { platformPermsSection(c, tick) }
    SectionCard("Where data is sent", sectionIcon("storage"), c) {
        if (decl.about.backends.isEmpty()) Body("No backend declared.", c)
        decl.about.backends.forEach { KeyValue(it.id, listOf(it.kind, it.mesh, it.why).filter { v -> v.isNotBlank() }.joinToString("  ·  "), c) }
    }
    SectionCard("Fleet sign-in", sectionIcon("perms"), c) { Body("Not available: this library has no source for the sign-in state.", c) }
}

@Composable
private fun HealthPage(decl: FleetConfigsDecl, c: ThemeColors) {
    val scope = rememberCoroutineScope()
    val answers = remember { mutableStateMapOf<String, String>() }
    var checking by remember { mutableStateOf(false) }
    SectionCard("Fleet link", sectionIcon("storage"), c) {
        val probed = decl.about.backends.filter { it.mesh.startsWith("http") }
        if (probed.isEmpty()) Body("Not available: no backend with a mesh address is declared.", c)
        probed.forEach { KeyValue(it.id, "mesh " + it.mesh + "  ·  " + (answers[it.id] ?: "not checked"), c) }
        KeyValue("Public route", "not available: the declaration carries the mesh address only", c)
        if (probed.isNotEmpty()) ActionButton(if (checking) "Checking…" else "Check now", c, "fleetcfg_health_check") {
            if (!checking) scope.launch {
                checking = true
                probed.forEach { b ->
                    answers[b.id] = runCatching { platformHttpGet(b.mesh) }.fold(
                        { "answered" },
                        // an HTTP status is an answer: the route reached the server
                        { e -> val m = e.message.orEmpty(); if (m.startsWith("HTTP ")) "reached, " + m else "unreachable: " + m },
                    )
                }
                checking = false
            }
        }
    }
    SectionCard("Last errors", sectionIcon("storage"), c) {
        val release = FleetReleases.cached()?.error.orEmpty()
        val failed = answers.filterValues { it.startsWith("unreachable") }
        if (release.isBlank() && failed.isEmpty()) Body("None seen by this page. Crash reports are not available here: " + decl.about.crash.ifBlank { "no source is declared." }, c)
        if (release.isNotBlank()) KeyValue("Release check", release, c)
        failed.forEach { KeyValue(it.key, it.value, c) }
    }
}

@Composable
private fun StoragePage(decl: FleetConfigsDecl, c: ThemeColors, tick: Int) {
    var cleared by remember { mutableIntStateOf(0) }
    val sizes = platformStorageSizes(cleared)
    SectionCard("This app", sectionIcon("storage"), c) { platformStorageSection(c, tick, sizes) { cleared++ } }
    val stores = platformStoreSizes(decl.cacheStores)
    SectionCard("Per store", sectionIcon("storage"), c) {
        if (decl.cacheStores.isEmpty()) Body("The app declares no store.", c)
        decl.cacheStores.forEach { KeyValue(it.label, (stores[it.id] ?: "reading…") + "  ·  " + it.path, c) }
    }
}

@Composable
private fun BackupPage(decl: FleetConfigsDecl, c: ThemeColors) {
    SectionCard("Declared stores", sectionIcon("storage"), c) {
        if (decl.about.stores.isEmpty()) Body("No store declared in fleet-config.json.", c)
        decl.about.stores.forEach { KeyValue(it.id, listOf(it.cls, it.path, it.doc).filter { v -> v.isNotBlank() }.joinToString("  ·  "), c) }
    }
    SectionCard("Export and import", sectionIcon("storage"), c) {
        Body("Not available in this app: the fleet backup path is read by the fleet's trusted apps, not from this page. Data export writes this app's data to a file.", c)
    }
}
