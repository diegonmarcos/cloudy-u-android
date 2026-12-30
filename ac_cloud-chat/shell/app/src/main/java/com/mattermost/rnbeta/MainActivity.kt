package com.mattermost.rnbeta

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.cloudlib.webengine.OfflineFallback
import com.diegonmarcos.cloudlib.webengine.WebDownloads
import com.diegonmarcos.cloudlib.webengine.WebNotifications
import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.superapp.perms.PermsGate
import com.diegonmarcos.superapp.perms.PermsLink
import com.diegonmarcos.superapp.perms.PermsNeeds
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** #2339 the whole app: the web client in a WebView, and the duties a page cannot do. */
@SuppressLint("SetTextI18n")
class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var banner: TextView
    /** #2484 which page of [ChatShell] is shown; [revision] re-reads the stored choices for Apps Configs. */
    private var section by mutableStateOf(PAGE_CHAT)
    private var revision by mutableIntStateOf(0)
    private var locked by mutableStateOf(false)
    private lateinit var server: String
    private lateinit var record: Server
    private var deepLink: String? = null

    private var page: JavaScriptReplyProxy? = null
    private var pendingText = ""
    private var pendingFiles = listOf<Uri>()
    private var chooser: ValueCallback<Array<Uri>>? = null
    private var shot: Uri? = null
    private var signInTried = false
    private var cacheTried: String? = null
    private var rerouted = false
    private var attempt = 0
    private var backgroundedAt = 0L
    private var unlocked = false
    private var prompting = false
    private var onUnlock: (() -> Unit)? = null

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) = runOnUiThread { if (banner.visibility == View.VISIBLE) retry() else state() }
        override fun onLost(n: Network) = runOnUiThread { offline("offline: no network") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        record = Api.current(this)
        server = Api.server(this)
        web = CloudWeb.create(this, WebProfile.APP_PAGE)
        web.settings.allowFileAccess = false
        web.webViewClient = client
        web.webChromeClient = chrome
        WebDownloads.attach(web)
        // #2457 dark from the first frame, and a Notification API so the page does not say the browser has none
        web.setBackgroundColor(Color.parseColor("#191B1F"))
        WebNotifications.attach(web, Api.servers(this).flatMap { it.urls() }.toSet()) {
            PermsLink.open(this, "notifications", PermsNeeds.idsFor(this, listOf(Manifest.permission.POST_NOTIFICATIONS)))
        }
        bridge()
        banner = TextView(this).apply {
            setBackgroundColor(Color.parseColor("#2D2540"))
            setTextColor(Color.parseColor("#E9D8FD"))
            gravity = Gravity.CENTER
            setPadding(24, 16, 24, 16)
            visibility = View.GONE
            setOnClickListener { retry() }
            setOnLongClickListener { chooseServer(); true }
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#1A1D21"))
            addView(web)
            addView(banner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        section = savedInstanceState?.getString(STATE_SECTION) ?: PAGE_CHAT
        // Added before setContent: what the page composes (Settings, Profile) takes Back before this does.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        locked -> moveTaskToBack(true)
                        section != PAGE_CHAT -> section = PAGE_CHAT
                        web.canGoBack() -> web.goBack()
                        else -> moveTaskToBack(true)
                    }
                }
            },
        )
        setContent {
            ChatShell(
                section,
                onSection = { section = it },
                locked = locked,
                onUnlock = { authenticate { unlock() } },
                configs = { Configs() },
            ) { AndroidView(factory = { root }, modifier = Modifier.fillMaxSize()) }
        }
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
        connect()
        take(intent)
    }

    @androidx.compose.runtime.Composable
    private fun Configs() {
        revision.let { ChatConfigs(record, server, Api.servers(this), lockOn(), ::chooseServer, ::setLock) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SECTION, section)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
        WebNotifications.clicked(web, intent)
    }

    /** #2405 mesh first, public fallback: loads the route that answers, on [path] of it. */
    private fun connect(path: String = "") {
        val wanted = record
        Thread {
            val url = Api.resolve(this, wanted)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                server = url ?: server
                // a deep link that arrived before the route was known wins over the start page
                web.loadUrl(deepLink?.let { server + it } ?: (server + path))
                deepLink = null
                if (url == null) offline("${wanted.name} is unreachable on " + wanted.urls().joinToString(" and ") { it.substringAfter("://") })
            }
        }.start()
    }

    private fun pathOf(url: String?): String = url?.let { u -> record.urls().firstOrNull { u.startsWith("$it/") }?.let { u.removePrefix(it) } }.orEmpty()

    /** Deep links, the SuperApp's unread rows, a tapped notification and the share sheet. */
    private fun take(i: Intent?) {
        val link = PageLink.consume(i)?.let { ChatUnreadRows.deepLink(it.kind, it.seg(0), it.seg(1), it.seg(2)) }
            ?: i?.data?.takeIf { it.scheme == "mattermost" }?.toString()
        val url = ShellRules.deepLink(link, record.urls(), server) ?: i?.getStringExtra(EXTRA_URL)
        if (url != null && ShellRules.staysInApp(url, server, BuildConfig.IN_APP_DOMAIN)) {
            if (web.url == null) deepLink = url.removePrefix(server) else web.loadUrl(url)
        }
        i?.removeExtra(EXTRA_URL)
        if (i?.action == Intent.ACTION_SEND || i?.action == Intent.ACTION_SEND_MULTIPLE) {
            pendingText = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            @Suppress("DEPRECATION")
            pendingFiles = if (i.action == Intent.ACTION_SEND_MULTIPLE) i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            // only other apps' content: a file:// uri could name this app's own files
            pendingFiles = pendingFiles.filter { it.scheme == "content" }
            i.action = Intent.ACTION_MAIN
            state()
            if (page == null) Toast.makeText(this, "Sign in, then pick where to share", Toast.LENGTH_LONG).show()
        }
    }

    // ── the page's side: window.c3Native (main frame of the server only) ─────────────────────────────────────────

    private fun bridge() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val origins = Api.servers(this).flatMap { it.urls() }.toSet()
        WebViewCompat.addWebMessageListener(web, "c3Native", origins) { _, message, _, isMainFrame, reply ->
            if (!isMainFrame) return@addWebMessageListener
            val m = runCatching { JSONObject(message.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
            page = reply
            when (m.optString("type")) {
                "ready" -> state()
                "lock" -> setLock(m.optBoolean("on"))
                "servers" -> chooseServer()
                "probe" -> probe(m.optString("url"))
                "saveServer" -> m.optJSONObject("server")?.let { Server.parse(it) }?.let { saveServer(it) }
                "removeServer" -> { Api.remove(this, m.optString("id")); recreate() }
                "useServer" -> use(m.optString("id"))
                // #2484 drawn inside the shared scaffold, under its Settings
                "configs" -> FleetConfigsEntries.open(this, if (m.optString("page") == "about") FleetConfigsPage.About else FleetConfigsPage.General)
                "share" -> share(m.optString("channelId"))
                "shareCancel" -> { pendingText = ""; pendingFiles = emptyList() }
            }
        }
        // Mattermost's "open in the app" landing page is for browsers; this is the app
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, "localStorage.setItem('__landingPageSeen__','true')", origins)
        }
    }

    private fun lockOn() = Api.prefs(this).getBoolean("lock", false)

    private fun state() {
        revision++
        val share = listOfNotNull(
            pendingFiles.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) "1 file" else "${it.size} files" },
            pendingText.takeIf { it.isNotEmpty() }?.take(80),
        ).joinToString(" · ")
        val tunnel = getSystemService(ConnectivityManager::class.java).let { it.getNetworkCapabilities(it.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        page?.postMessage(
            JSONObject().put("type", "state").put("lock", lockOn()).put("share", share)
                .put("servers", JSONArray(Api.servers(this).map { it.json() }))
                .put("active", JSONObject().put("id", record.id).put("url", server).put("route", record.routeOf(server)))
                .put("tunnel", tunnel).toString(),
        )
    }

    /** #2405 the real answer of one route, asked from the phone (no browser cross-origin rule in the way). */
    private fun probe(input: String) {
        val url = ShellRules.serverUrl(input) ?: return
        Thread {
            val p = Api.ping(url, 10_000)
            runOnUiThread {
                page?.postMessage(JSONObject().put("type", "probe").put("url", url).put("ok", p.ok).put("ms", p.ms).put("version", p.version).put("error", p.error).toString())
            }
        }.start()
    }

    private fun saveServer(next: Server) {
        Api.save(this, next)
        // new URLs or a new route of the server on screen: reconnect (the page's bridge is filed per origin)
        if (next.id == record.id && next.urls() != record.urls()) recreate() else {
            if (next.id == record.id) record = next
            state()
        }
    }

    private fun share(channelId: String) {
        val text = pendingText
        val files = pendingFiles
        if (channelId.isEmpty() || (text.isEmpty() && files.isEmpty())) return
        pendingText = ""
        pendingFiles = emptyList()
        val target = server
        Thread {
            val error = runCatching {
                // five files per post is the server's limit
                val ids = files.map { uri ->
                    JSONObject(Api.upload(target, channelId, fileName(uri), contentResolver.openInputStream(uri)!!))
                        .getJSONArray("file_infos").getJSONObject(0).getString("id")
                }
                val parts = if (ids.isEmpty()) listOf(emptyList()) else ids.chunked(5)
                parts.forEachIndexed { n, part ->
                    Api.call(target, "POST", "/posts", ShellRules.postBody(channelId, if (n == 0) text else "", fileIds = part).toString())
                }
            }.exceptionOrNull()
            if (error != null) runOnUiThread {
                pendingText = text
                pendingFiles = files
                Toast.makeText(this, "Share failed: ${error.message}", Toast.LENGTH_LONG).show()
                state()
            }
        }.start()
    }

    private fun fileName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "file"

    // ── pages, sign-in, offline ────────────────────────────────────────────────────────────────────────────────

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (ShellRules.staysInApp(url, server, BuildConfig.IN_APP_DOMAIN)) return false
            val deep = ShellRules.deepLink(url, record.urls(), server)
            if (deep != null) view.loadUrl(deep) else if (request.isForMainFrame) CloudWeb.openInCloudBrowser(this@MainActivity, url)
            return true
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (cacheTried == null) {
                banner.visibility = View.GONE
                attempt = 0
            }
            state()
            if (ShellRules.isLoginPage(url, server) && !signInTried) selfHeal()
            else if (Api.signedIn(server)) Notifications.registerCurrent(this@MainActivity, server)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val url = request.url.toString()
            val wait = OfflineFallback.retryDelayMs(error.errorCode, url, attempt, cacheTried)
            if (wait != null) {
                attempt++
                view.postDelayed({ view.loadUrl(url) }, wait)
            } else if (cacheTried == null && !rerouted && record.urls().size > 1) {
                // #2405 the route stopped answering: probe again and take the other one
                rerouted = true
                attempt = 0
                connect(pathOf(url))
            } else if (OfflineFallback.shouldServeCache(error.errorCode, url, cacheTried)) {
                cacheTried = url
                view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                offline("offline copy · ${SimpleDateFormat("HH:mm", Locale.US).format(Date())}")
                view.loadUrl(url)
            } else {
                offline("offline: ${error.description}")
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            offline("certificate not trusted, issued by ${error.certificate.issuedBy.dName}")
        }
    }

    private fun offline(text: String) {
        banner.text = "$text · tap to retry, hold for servers"
        banner.visibility = View.VISIBLE
    }

    private fun retry() {
        rerouted = false
        cacheTried = null
        attempt = 0
        web.settings.cacheMode = WebSettings.LOAD_DEFAULT
        banner.visibility = View.GONE
        connect(pathOf(web.url))
    }

    /** #2163 once per start: the vault's Mattermost login, so a lost session signs itself in again. */
    private fun selfHeal() {
        signInTried = true
        Thread {
            val script = runCatching {
                val login = AccountClient.credential(this, "mattermost.login")
                val password = AccountClient.credential(this, "mattermost.password")
                // the vault's password belongs to the vault's login: another identity set on the server signs in by hand
                if (login.present && password.present && (record.login.isEmpty() || record.login == login.value)) ShellRules.loginScript(login.value, password.value) else null
            }.getOrNull() ?: return@Thread
            runOnUiThread { if (ShellRules.isLoginPage(web.url, server)) web.evaluateJavascript(script, null) }
        }.start()
    }

    /** The native list, for when no server page can load: every server with its routes; choose, edit, add. */
    private fun chooseServer() {
        val servers = Api.servers(this)
        val labels = servers.map { (if (it.id == record.id) "✓ " else "") + it.name + "\n" + it.urls().joinToString(", ") { u -> u.substringAfter("://") } }
        AlertDialog.Builder(this).setTitle("Your servers").setItems(labels.toTypedArray()) { _, i -> use(servers[i].id) }
            .setPositiveButton("Add a server") { _, _ -> editServer(null) }
            .setNeutralButton("Edit this one") { _, _ -> editServer(record) }
            .setNegativeButton("Close", null).show()
    }

    private fun editServer(old: Server?) {
        fun field(hint: String, value: String) = EditText(this).apply { this.hint = hint; isSingleLine = true; setText(value) }
        val name = field("Display name", old?.name.orEmpty())
        val mesh = field("Mesh URL", old?.mesh.orEmpty())
        val public = field("Public URL", old?.public.orEmpty())
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(mesh); addView(public) }
        val dialog = AlertDialog.Builder(this).setTitle(if (old == null) "Add a server" else "Edit ${old.name}").setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val next = Server.parse(
                    (old?.json() ?: JSONObject()).put("name", name.text.toString()).put("mesh", mesh.text.toString()).put("public", public.text.toString()),
                )
                if (next == null) Toast.makeText(this, "Not a server address", Toast.LENGTH_LONG).show() else { Api.save(this, next); use(next.id) }
            }
        if (old != null) dialog.setNeutralButton("Remove") { _, _ -> Api.remove(this, old.id); recreate() }
        dialog.show()
    }

    private fun use(id: String) {
        Api.prefs(this).edit().putString("server", id).remove("url").apply()
        recreate()
    }

    // ── files, camera, microphone ──────────────────────────────────────────────────────────────────────────────

    private val chrome = object : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            chooser?.onReceiveValue(null)
            chooser = callback
            // asking is the Perms page's job (#1515): a capture without the camera grant opens it
            if (params.isCaptureEnabled) PermsGate.prompt(this@MainActivity, listOf("camera"), feature = "chat")
            openChooser(params.createIntent(), params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            if (ShellRules.serverUrl(request.origin.toString()) != server) return request.deny()
            val wanted = request.resources.mapNotNull {
                when (it) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "microphone" to Manifest.permission.RECORD_AUDIO
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "camera" to Manifest.permission.CAMERA
                    else -> null
                }
            }
            val missing = wanted.filter { checkSelfPermission(it.second) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) return request.grant(request.resources)
            PermsGate.prompt(this@MainActivity, missing.map { it.first }, feature = "chat")
            request.deny()
        }
    }

    private fun openChooser(files: Intent, multiple: Boolean) {
        files.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        val pick = Intent.createChooser(files, "Attach")
        shot = null
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            shot = runCatching {
                contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "chat-${System.currentTimeMillis()}.jpg") },
                )
            }.getOrNull()
            shot?.let {
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, it)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                camera.clipData = ClipData.newRawUri("", it)
                pick.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
            }
        }
        if (runCatching { startActivityForResult(pick, REQUEST_FILES) }.isFailure) {
            chooser?.onReceiveValue(null)
            chooser = null
        }
    }

    @Deprecated("the platform activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_UNLOCK) {
            prompting = false
            if (resultCode == RESULT_OK) onUnlock?.invoke()
            return
        }
        if (requestCode != REQUEST_FILES) return
        var uris = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        data?.clipData?.let { c -> uris = Array(c.itemCount) { c.getItemAt(it).uri } }
        val photo = shot
        if (resultCode == RESULT_OK && uris == null && photo != null) uris = arrayOf(photo)
        else photo?.let { runCatching { contentResolver.delete(it, null, null) } }
        chooser?.onReceiveValue(uris)
        chooser = null
    }

    // ── biometric lock ─────────────────────────────────────────────────────────────────────────────────────────

    private fun setLock(on: Boolean) {
        if (on && !getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            Toast.makeText(this, "Set a screen lock on the phone first", Toast.LENGTH_LONG).show()
            return state()
        }
        authenticate {
            Api.prefs(this).edit().putBoolean("lock", on).apply()
            unlock()
            state()
        }
    }

    private fun unlock() {
        unlocked = true
        locked = false
        web.visibility = View.VISIBLE
    }

    /** Fingerprint, face or the phone's PIN. */
    private fun authenticate(then: () -> Unit) {
        if (prompting) return
        onUnlock = then
        prompting = true
        if (Build.VERSION.SDK_INT >= 30) {
            BiometricPrompt.Builder(this).setTitle("Cloud Chat")
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        prompting = false
                        then()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        prompting = false
                    }
                })
        } else {
            @Suppress("DEPRECATION")
            val confirm = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Cloud Chat", null)
            if (confirm == null) {
                prompting = false
                then()
            } else {
                startActivityForResult(confirm, REQUEST_UNLOCK)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (prompting) return
        if (ShellRules.mustLock(lockOn(), backgroundedAt, SystemClock.elapsedRealtime(), BuildConfig.LOCK_AFTER_SECONDS)) unlocked = false
        else if (!lockOn()) unlocked = true
        if (!unlocked && lockOn()) {
            locked = true
            web.visibility = View.INVISIBLE
            authenticate { unlock() }
        }
    }

    override fun onStop() {
        super.onStop()
        if (unlocked) backgroundedAt = SystemClock.elapsedRealtime()
        android.webkit.CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "c3.url"
        private const val STATE_SECTION = "c3.section"
        private const val REQUEST_FILES = 1
        private const val REQUEST_UNLOCK = 2
    }
}
