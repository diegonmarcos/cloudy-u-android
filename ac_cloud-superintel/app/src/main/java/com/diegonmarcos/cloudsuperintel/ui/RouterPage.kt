package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.SiColors
import com.diegonmarcos.cloudsuperintel.RouterDecl
import com.diegonmarcos.cloudsuperintel.RouterStatus
import com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.router_auth
import com.diegonmarcos.cloudsuperintel.res.router_checking
import com.diegonmarcos.cloudsuperintel.res.router_endpoints
import com.diegonmarcos.cloudsuperintel.res.router_experts
import com.diegonmarcos.cloudsuperintel.res.router_models
import com.diegonmarcos.cloudsuperintel.res.router_no_answer
import com.diegonmarcos.cloudsuperintel.res.router_no_door
import com.diegonmarcos.cloudsuperintel.res.router_refresh
import com.diegonmarcos.cloudsuperintel.res.router_routes
import com.diegonmarcos.cloudsuperintel.res.router_up

/** The test tags of Models > Router. */
object RouterTags {
    const val PAGE = "router_page"
    const val STATUS = "router_status"
    const val ENDPOINT = "router_endpoint_"
}

/** #2503 Models > Router: every declared model API, its live state, what it routes and its endpoints. */
@Composable
fun RouterPage(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    val providers = remember { RouterDecl.fromSections(String(java.util.Base64.getDecoder().decode(BuildConfig.UI_SECTIONS_B64))) }
    var round by remember { mutableIntStateOf(0) }
    val status by produceState<RouterStatus?>(null, round) {
        value = null
        value = withContext(Dispatchers.IO) { RouterStatus.probe(DeviceSpecialists.gatewayDoors(ctx), DeviceSpecialists::httpGet) }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag(RouterTags.PAGE), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        providers.forEach { p ->
            Text(p.label, style = MaterialTheme.typography.titleLarge, color = ink)
            Text(p.service, style = MaterialTheme.typography.bodySmall, color = dim)
            Column(Modifier.fillMaxWidth().testTag(RouterTags.STATUS)) {
                val s = status
                if (s == null) Text(stringResource(Res.string.router_checking), color = dim)
                else {
                    if (s.doors.isEmpty()) Text(stringResource(Res.string.router_no_door), color = MaterialTheme.colorScheme.error)
                    s.doors.forEach { d ->
                        val word = if (d.up) stringResource(Res.string.router_up) else if (d.code == 0) stringResource(Res.string.router_no_answer) else "HTTP ${d.code}"
                        Text("${d.name}: $word", color = if (d.up) colorOk() else MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(Res.string.router_experts, s.experts?.toString() ?: "?"), color = ink)
                    Text(stringResource(Res.string.router_models, s.models?.size?.toString() ?: "?"), color = ink)
                    s.models?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = dim) }
                }
                TextButton(onClick = { round++ }) { Text(stringResource(Res.string.router_refresh)) }
            }
            Text(stringResource(Res.string.router_auth, p.auth), style = MaterialTheme.typography.bodySmall, color = dim)
            Text(stringResource(Res.string.router_routes), style = MaterialTheme.typography.titleMedium, color = ink)
            p.routes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = dim) }
            Text(stringResource(Res.string.router_endpoints), style = MaterialTheme.typography.titleMedium, color = ink)
            p.endpoints.forEach { e ->
                Text("${e.method} ${e.path}  ${e.what}", style = MaterialTheme.typography.bodySmall, color = ink, modifier = Modifier.testTag(RouterTags.ENDPOINT + e.path))
            }
        }
    }
}

@Composable
private fun colorOk() = SiColors.ok
