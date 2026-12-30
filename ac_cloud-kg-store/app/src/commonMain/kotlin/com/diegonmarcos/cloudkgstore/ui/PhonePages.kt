package com.diegonmarcos.cloudkgstore.ui

import com.diegonmarcos.cloudkgstore.str
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudkgstore.KgHost
import com.diegonmarcos.cloudkgstore.PhoneApp
import com.diegonmarcos.cloudkgstore.PhoneApps
import com.diegonmarcos.cloudkgstore.PhoneDetail

/**
 * Phone > Apps: the installed apps index read from PackageManager on this phone (package, version, permissions, components).
 * The list is filtered here; a tap opens one app's permissions (granted first) and its activities, services, receivers and
 * providers. Nothing is stored or sent.
 */
@Composable
fun PhoneAppsPage(host: KgHost) {
    if (!host.hasPackageManager) { Column(Modifier.fillMaxSize()) { KgHeading(str("phone_apps_title")); KgNote(str("phone_apps_device")) }; return }
    var all by remember { mutableStateOf<List<PhoneApp>?>(null) }
    var q by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<PhoneDetail?>(null) }
    LaunchedEffect(Unit) { all = host.phoneApps() }
    LaunchedEffect(open) { detail = open?.let { host.phoneDetail(it) } }
    host.Back(open != null) { open = null }

    val d = detail
    if (open != null) {
        if (d == null) KgNote(str("status_busy")) else AppDetail(d)
        return
    }
    val rows = PhoneApps.filter(all.orEmpty(), q, system)
    Column(Modifier.fillMaxSize()) {
        KgQueryBar(q, { q = it }, str("phone_hint"), false, {}, null)
        KgChips(listOf("user" to str("phone_user"), "all" to str("phone_all")), if (system) "all" else "user") { system = it == "all" }
        KgNote(if (all == null) str("status_busy") else str("phone_count", rows.size, all.orEmpty().size))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(rows, key = { it.pkg }) { a ->
                KgRow(a.label, a.pkg, a.version + " (" + a.code + ")" + if (a.system) " · " + str("phone_system") else "", onClick = { open = a.pkg })
            }
        }
    }
}

@Composable
private fun AppDetail(d: PhoneDetail) {
    val perms = PhoneApps.orderedPermissions(d.permissions)
    LazyColumn(Modifier.fillMaxSize()) {
        item { KgRow(d.app.label, d.app.pkg, str("phone_version", d.app.version, d.app.code) + if (d.app.installer.isBlank()) "" else " · " + str("phone_installer", d.app.installer)) }
        item { KgHeading(str("phone_permissions", perms.size)) }
        items(perms) { p -> KgRow(PhoneApps.shortName(p.name), if (p.granted) str("phone_granted") else str("phone_not_granted")) }
        item { KgHeading(str("phone_activities", d.activities.size)) }
        items(d.activities) { KgRow(it) }
        item { KgHeading(str("phone_services", d.services.size)) }
        items(d.services) { KgRow(it) }
        item { KgHeading(str("phone_receivers", d.receivers.size)) }
        items(d.receivers) { KgRow(it) }
        item { KgHeading(str("phone_providers", d.providers.size)) }
        items(d.providers) { KgRow(it) }
    }
}
