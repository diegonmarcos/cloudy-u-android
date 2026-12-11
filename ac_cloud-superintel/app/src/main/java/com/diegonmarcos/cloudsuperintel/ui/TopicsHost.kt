package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudsuperintel.MattermostBackend
import com.diegonmarcos.cloudsuperintel.TopicsDecl
import com.diegonmarcos.cloudsuperintel.TopicsModel

/**
 * The Topics section over the live source: the C3-bot direct chat and the C3 Bot group (and any other group the server's markers
 * name), read from Cloud Chat through libs:chat and kept current by its websocket; until then the declared default.
 */
@Composable
fun TopicsHost(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val model = remember(ctx) { TopicsModel(MattermostBackend(ctx), TopicsDecl.baked, scope) }
    DisposableEffect(model) { model.start(); onDispose { model.stop() } }
    // #2093 the fleet unread report (`unread/report`): the Topics unread by name, republished whenever the data changes
    LaunchedEffect(model.data) { com.diegonmarcos.superapp.devtools.UnreadReport.publish(ctx, com.diegonmarcos.cloudsuperintel.SiUnreadReport.build(model.data, System.currentTimeMillis())) }
    TopicsScreen(model.data, onSend = model::send, onOpen = model::opened, onVote = model::vote, modifier = modifier)
}
