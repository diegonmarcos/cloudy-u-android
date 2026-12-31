package com.diegonmarcos.cloudagenda

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudagenda.data.IdbTasksDocument
import com.diegonmarcos.cloudagenda.ui.TasksApp
import com.diegonmarcos.cloudagenda.ui.WebTasksEnv
import com.diegonmarcos.fleet.platform.AppPlatform

/** The browser's MainActivity: the generated page entry calls it; the screens are the APK's (src/commonMain). */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val scope = rememberCoroutineScope()
    var env by remember { mutableStateOf<WebTasksEnv?>(null) }
    LaunchedEffect(Unit) { env = WebTasksEnv(platform, IdbTasksDocument.open(), scope) }
    env?.let { TasksApp(it) }
}
