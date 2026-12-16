package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.superapp.ops.charts.OpsBar
import com.diegonmarcos.superapp.ops.charts.OpsBarList
import com.diegonmarcos.superapp.ops.charts.OpsColumn
import com.diegonmarcos.superapp.ops.charts.OpsDataTable
import com.diegonmarcos.superapp.ops.charts.OpsDonut
import com.diegonmarcos.superapp.ops.charts.OpsKpiCard
import com.diegonmarcos.superapp.ops.charts.OpsPanel
import com.diegonmarcos.superapp.ops.charts.OpsRow
import com.diegonmarcos.superapp.ops.charts.OpsSlice
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of the Probes and Checks pages (one place, read by the render test). */
object ProbesTags {
    const val FORM = "probes_form"
    const val SUGGEST = "probes_suggest"
    const val RUN = "probes_run"
    const val RESULT = "probes_result"
    const val HISTORY = "probes_history"
    const val CHECKS_HEADER = "checks_header"
    const val CHECKS_KPIS = "checks_kpis"
    const val CHECKS_SUITES = "checks_suites"
    const val CHECKS_TABLE = "checks_table"
    fun field(f: String) = "probes_field:$f"
    fun checkField(f: String) = "checks_field:$f"
}

private suspend fun bearer(ctx: android.content.Context): String = withContext(Dispatchers.IO) { runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("") }
