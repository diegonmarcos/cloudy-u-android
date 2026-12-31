package com.diegonmarcos.cloudme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import org.json.JSONArray as EngineArray

/** The engine answers in org.json; [TasksModel] and the shared views read the same text as kotlinx. */
internal fun EngineArray.shared(): JsonArray = parseJson(toString()) as JsonArray

fun TasksModel.items(events: EngineArray, todos: EngineArray): List<TaskItem> = items(events.shared(), todos.shared())

/**
 * Profile > Tasks (ticket #1150): the former Agenda and Todo pages as one, over the same cal engine data
 * ([CalEngineClient]): a Day view (one day's events and tasks, with Overdue on today), a Subject view (open tasks
 * per subject = the engine's collection) and a Calendar month (days with something are marked; a tap picks the day).
 * With no engine or no account every view says it is empty; nothing is invented.
 */
@Composable
fun TasksScreen(modifier: Modifier = Modifier, subject: String = "", openTarget: String = "") {
    val ctx = LocalContext.current
    val engine = remember { CalEngineClient(ctx) }
    var items by remember { mutableStateOf<List<TaskItem>>(emptyList()) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                check(engine.check() is CalEngineClient.Check.Ready) { ctx.getString(R.string.cal_engine_missing_title) }
                TasksModel.items(engine.events(now - 31L * DAY_MS, now + 62L * DAY_MS), engine.todos())
            }
        }
        items = loaded.getOrDefault(emptyList())
        notice = loaded.exceptionOrNull()?.message
    }
    val openLabel = if (openTarget.isBlank()) "" else stringResource(R.string.tasks_open_external, ExternalApps.labelFor(openTarget))
    TasksContent(TasksModel.forSubject(items, subject), notice, modifier, openTarget = openTarget, openLabel = openLabel)
}
