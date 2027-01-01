package com.diegonmarcos.cloudsuperintel.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.diegonmarcos.cloudsuperintel.CompositeBackend
import com.diegonmarcos.cloudsuperintel.FeedBackend
import com.diegonmarcos.cloudsuperintel.create
import com.diegonmarcos.cloudsuperintel.MattermostBackend
import com.diegonmarcos.cloudsuperintel.TopicsDecl
import com.diegonmarcos.cloudsuperintel.baked
import com.diegonmarcos.cloudsuperintel.TopicsFileCache
import com.diegonmarcos.cloudsuperintel.TopicsFiles
import com.diegonmarcos.cloudsuperintel.TopicsForeground
import com.diegonmarcos.cloudsuperintel.TopicsModel
import com.diegonmarcos.cloudsuperintel.TopicsNotifier
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.topics_action_failed
import com.diegonmarcos.cloudsuperintel.res.topics_attach_failed
import com.diegonmarcos.cloudsuperintel.res.topics_delete
import com.diegonmarcos.cloudsuperintel.res.topics_download_failed
import com.diegonmarcos.cloudsuperintel.res.topics_edit
import com.diegonmarcos.cloudsuperintel.res.topics_file_too_big
import com.diegonmarcos.cloudsuperintel.res.topics_no_user

/**
 * The Topics section over its two independent sources (#2092): the direct C3 Bot feed (fleet bearer from Cloud Account, no Mattermost)
 * and Cloud Chat through libs:chat (every other conversation, and the C3 Bot mirror only while the feed is down). The last load is kept
 * as an offline copy; a message that arrives while the app is not on screen is notified.
 */
@Composable
fun TopicsHost(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val model = remember(app) {
        val decl = TopicsDecl.baked
        val feed = FeedBackend.create(app, decl)
        // #2103 P2 a notification opens its own chat (the feed's DM or topic, or the Cloud Chat conversation)
        val notifier = TopicsNotifier(app, com.diegonmarcos.cloudsuperintel.TopicsReceiveWorker.linkOf(feed))
        TopicsModel(
            CompositeBackend(feed, MattermostBackend(app), decl), decl, scope,
            cache = TopicsFileCache(app), notify = notifier::post,
            outboxStore = TopicsFileCache(app, TopicsFiles.OUTBOX_FILE),   // #2103 P3 the outbox survives a restart
        )
    }
    DisposableEffect(model) {
        model.start()
        // #2103 P1c a source that is down is retried at once when the network changes
        val net = com.diegonmarcos.cloudsuperintel.TopicsNetwork.watch(app) { model.networkChanged() }
        onDispose { net.close(); model.stop() }
    }
    val owner = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<LifecycleOwner>().firstOrNull()
    DisposableEffect(owner) {
        if (owner == null) return@DisposableEffect onDispose { }
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_START) TopicsForeground.on = true else if (e == Lifecycle.Event.ON_STOP) TopicsForeground.on = false }
        TopicsForeground.on = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o); TopicsForeground.on = false }
    }
    // #2093 the fleet unread report (`unread/report`): the Topics unread by name, republished whenever the data changes
    LaunchedEffect(model.data) { com.diegonmarcos.superapp.devtools.UnreadReport.publish(app, com.diegonmarcos.cloudsuperintel.SiUnreadReport.build(model.data, System.currentTimeMillis())) }
    var pickFor by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val to = pickFor; pickFor = ""
        if (uri != null && to.isNotEmpty()) {
            // #2103 P5 one size limit per destination, the same as its server's (a C3 Bot chat: the feed's)
            when (val f = TopicsFiles.pick(app, uri, TopicsFiles.maxFor(to, TopicsDecl.baked))) {
                is TopicsFiles.Picked.TooBig -> Toast.makeText(app, uiString(Res.string.topics_file_too_big, f.name, f.max / 1_048_576), Toast.LENGTH_LONG).show()
                TopicsFiles.Picked.Unreadable -> Toast.makeText(app, uiString(Res.string.topics_attach_failed), Toast.LENGTH_SHORT).show()
                is TopicsFiles.Picked.Ok -> model.attach(to, f.name, f.bytes) { ok -> if (!ok) android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(app, uiString(Res.string.topics_attach_failed), Toast.LENGTH_SHORT).show() } }
            }
        }
    }
    // #2103 P9 the device link's scanner: a photo of the new device's QR, read back to its code
    var scanDone by remember { mutableStateOf<((String?) -> Unit)?>(null) }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        val done = scanDone; scanDone = null
        done?.invoke(bmp?.let { com.diegonmarcos.cloudsuperintel.TopicsQr.decode(it) })
    }
    TopicsScreen(
        model.data, onSend = { c, t -> model.send(c, t) }, onOpen = model::opened, onVote = model::vote, modifier = modifier,
        onReply = { c, t, r -> model.send(c, t, r) }, onReact = model::react,
        onAttach = { c -> pickFor = c; picker.launch("*/*") },
        onLoadOlder = model::loadOlder, onRetry = model::flushOutbox, onDiscard = model::discard,
        onFileBytes = { f, done -> model.download(f) { b -> android.os.Handler(android.os.Looper.getMainLooper()).post { done(b) } } },
        // #2103 P6-P8 edit / delete my message (the server's refusal is said), forward, a new direct chat by username, the server search
        onEdit = { id, t -> model.edit(id, t) { ok -> if (!ok) onMain { Toast.makeText(app, uiString(Res.string.topics_action_failed, uiString(Res.string.topics_edit)), Toast.LENGTH_SHORT).show() } } },
        onDelete = { id -> model.delete(id) { ok -> if (!ok) onMain { Toast.makeText(app, uiString(Res.string.topics_action_failed, uiString(Res.string.topics_delete)), Toast.LENGTH_SHORT).show() } } },
        onForward = model::forward,
        onStartDm = { u -> model.startDm(u) { id -> onMain { if (id == null) { Toast.makeText(app, uiString(Res.string.topics_no_user, u), Toast.LENGTH_SHORT).show() } else { com.diegonmarcos.cloudsuperintel.SiOpen.row = com.diegonmarcos.cloudsuperintel.SiOpen.Row(com.diegonmarcos.cloudsuperintel.TopicsView.OTHER_PREFIX + id) } } } },
        onServerSearch = { q, done -> model.searchServer(q) { hits -> onMain { done(hits) } } },
        // #2103 P9 end-to-end encryption per chat (opt-in), the safety number, the device link
        onE2e = { c, done -> model.e2e(c, done) },
        onSetE2e = { c, on, done -> model.setE2e(c, on, done) },
        onLinkDevice = { code, done -> model.linkDevice(code, done) },
        onScanLink = { done -> scanDone = done; runCatching { scanner.launch(null) }.onFailure { scanDone = null; done(null) } },
        onOpenFile = { f ->
            model.download(f) { bytes ->
                val uri = bytes?.let { TopicsFiles.save(app, f.name, f.mime, it) }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (uri == null) Toast.makeText(app, uiString(Res.string.topics_download_failed), Toast.LENGTH_SHORT).show() else TopicsFiles.open(app, uri, f.mime)
                }
            }
        },
    )
}

/** Runs [f] on the main thread (the model answers on its IO thread). */
private fun onMain(f: () -> Unit) { android.os.Handler(android.os.Looper.getMainLooper()).post(f) }
