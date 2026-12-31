package com.diegonmarcos.cloudme

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicBoolean

/** Which of the two Agenda tabs a page is: an event and a task are the same row with a different date field. */
enum class AgendaMode { EVENTS, TODOS }

/** What the Agenda tab has to say: a notice (why there is nothing to draw) or the rows themselves. */
private sealed interface AgendaState {
    object Loading : AgendaState
    class Notice(val title: String, val body: String) : AgendaState
    class Events(val events: JSONArray) : AgendaState
    class Todos(val todos: JSONArray) : AgendaState
}

/**
 * Agenda — the one section that reads live data with no other app in front of
 * it. Both tabs are this screen in two modes, because an event and a task
 * are the same row with a different date field and the two lists would
 * otherwise be one composable copied twice.
 *
 * Both come from the cal ENGINE (Cloud-Lib-Cal.apk, reached through
 * [CalEngineClient]; this app no longer compiles libs:cal): events from its
 * cache of the ICS subscriptions, tasks from its CalDAV VTODO mirror — the
 * same engine and the same data Cloud Tasks shows. The engine answers from
 * its cache, never the network, but the bind itself waits on the main thread,
 * so the rows are fetched on a worker and drawn when they arrive.
 *
 * Nothing on screen is invented: with no account connected both lists are
 * empty and say so, and an engine that is missing or too old for this build
 * is a line naming the Store, never an empty list.
 *
 * 2026-10-16 owner decision: all apps must be Compose. The page is a composable; the
 * engine is asked from a LaunchedEffect and the answer is state.
 */
@Composable
fun AgendaScreen(mode: AgendaMode, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val engine = remember { CalEngineClient(ctx) }
    var state by remember(mode) { mutableStateOf<AgendaState>(AgendaState.Loading) }
    // Bumped by the first-open fetch, which re-reads the cache it just filled.
    var reload by remember(mode) { mutableIntStateOf(0) }

    LaunchedEffect(mode, reload) {
        val loaded = withContext(Dispatchers.IO) { load(ctx, engine, mode) }
        state = loaded
        if (loaded is AgendaState.Events && loaded.events.length() == 0 && syncStarted.compareAndSet(false, true)) {
            withContext(Dispatchers.IO) { runCatching { engine.sync() } }
            reload++
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
    ) {
        when (val s = state) {
            is AgendaState.Loading -> Unit
            is AgendaState.Notice -> AgendaNotice(s.title, s.body)
            is AgendaState.Events -> AgendaEvents(s.events.shared())
            is AgendaState.Todos -> AgendaTodos(s.todos.shared())
        }
    }
}

// ── the engine ───────────────────────────────────────────────────

/** Ask the engine (on a worker), or say why there is nothing to draw. */
private fun load(ctx: Context, engine: CalEngineClient, mode: AgendaMode): AgendaState {
    val todos = mode == AgendaMode.TODOS
    val why = engine.check()
    val rows = if (why is CalEngineClient.Check.Ready) runCatching {
        if (todos) engine.todos()
        else System.currentTimeMillis().let { now -> engine.events(now, now + HORIZON_DAYS * 24L * 60L * 60L * 1000L) }
    } else null
    val result = rows?.getOrNull()
    return when {
        why is CalEngineClient.Check.NotInstalled -> AgendaState.Notice(
            ctx.getString(R.string.cal_engine_missing_title), ctx.getString(R.string.cal_engine_missing, why.pkg))
        why is CalEngineClient.Check.TooOld -> AgendaState.Notice(
            ctx.getString(R.string.cal_engine_old_title), ctx.getString(R.string.cal_engine_old, why.pkg, why.found, why.needed))
        result != null && todos -> AgendaState.Todos(result)
        result != null -> AgendaState.Events(result)
        else -> AgendaState.Notice(
            ctx.getString(R.string.cal_engine_failed_title), rows?.exceptionOrNull()?.message.orEmpty())
    }
}

private const val HORIZON_DAYS = 30

/** Process-wide: the cache is shared by both tabs and by every instance, so the first-open
 *  fetch belongs to the process, not to a composition that is recreated on every rotation.
 *  Guarded rather than checked-then-set: two tab switches in quick succession would
 *  otherwise both see an empty cache and start their own fetch of the same feeds. */
private val syncStarted = AtomicBoolean(false)
