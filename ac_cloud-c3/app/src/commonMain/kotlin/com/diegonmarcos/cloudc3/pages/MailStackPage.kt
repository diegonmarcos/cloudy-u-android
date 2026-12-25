package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.Declarations

/** Loads GET /mail/stack once over [live] and shows the Tables page or one topology of data/mail_stack.json. One body for the APK and the web. */
@Composable
fun MailStackPage(view: String, live: FleetLive) {
    val decl = remember { Declarations.mailStack }
    var answer by remember { mutableStateOf<MailStack.Answer?>(null) }
    var banner by remember { mutableStateOf("loading the live mail stack...") }
    LaunchedEffect(Unit) {
        when (val r = live.get(decl.apiPath)) {
            is FleetLive.Result.Body -> {
                answer = MailStack.parseAnswer(r.text)
                banner = if (answer == null) "unreadable answer from ${decl.apiPath}" else answer!!.let { a ->
                    listOfNotNull("generated ${a.generatedAt}".takeIf { a.generatedAt.isNotBlank() }, a.reportError.takeIf { it.isNotBlank() }, a.liveError.takeIf { it.isNotBlank() }).joinToString("; ")
                }
            }
            is FleetLive.Result.Failed -> banner = "not served: ${decl.apiPath} unavailable (${r.why}); the API may not be deployed yet"
        }
    }
    val topo = decl.topology(view)
    if (topo != null) MailTopologyScreen(topo, decl, answer, banner)
    else {
        val version = ContainersSource.version
        val maps = remember(version) {
            OpsMaps.Sources(Declarations.opsMaps, Declarations.meshJson, TopologyModel.parseInfra(Declarations.infraSlice),
                Declarations.infraSlice, ContainersSource.current(), Declarations.fleet.domains)
        }
        MailTablesScreen(decl, answer, banner, Declarations.infraSlice, Declarations.fleet.domains, maps)
    }
}
