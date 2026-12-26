package com.diegonmarcos.cloudlib.webengine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * #2457 a WebView has no `Notification` API, so a web app (Cloud Chat) says the browser does not support notifications. The page
 * gets one whose notifications are Android's, on the given origins only; permission is the app's notification permission. This lib
 * asks for nothing (#1274): the host passes [ask], which opens its Permissions page (PermsNeeds + PermsLink).
 */
object WebNotifications {
    const val BRIDGE = "c3Notify"
    const val EXTRA_CLICK = "c3.notify"
    const val EXTRA_URL = "c3.notify.url"
    private const val CHANNEL = "web"
    private const val URLS = "c3_web_notification_urls"
    private const val ASKED = "c3_web_notifications_asked"

    fun attach(web: WebView, origins: Set<String>, ask: () -> Unit) {
        if (origins.isEmpty() || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val ctx = web.context.applicationContext
        WebViewCompat.addWebMessageListener(web, BRIDGE, origins) { view, message, origin, isMainFrame, reply ->
            if (isMainFrame) onMessage(ctx, view, message.data.orEmpty(), reply, origin.toString(), ask)
        }
        WebViewCompat.addDocumentStartJavaScript(web, script(permission(ctx)), origins)
    }

    /** The tap on a notification, handed back to the page's own onclick. */
    fun clicked(web: WebView, intent: Intent?) {
        val id = intent?.getIntExtra(EXTRA_CLICK, 0) ?: 0
        if (id > 0) web.evaluateJavascript("window.__c3Notify&&__c3Notify({click:$id})", null)
    }

    /** The page a tapped notification is about (its channel), once; null for any other intent. The intent carries only a key of
     *  what this app stored, so another app cannot make the host open an address of its own. */
    fun tappedUrl(ctx: Context, intent: Intent?): String? {
        val key = intent?.getIntExtra(EXTRA_URL, 0) ?: 0
        if (key == 0) return null
        intent?.removeExtra(EXTRA_URL)
        return ctx.getSharedPreferences(URLS, Context.MODE_PRIVATE).getString(key.toString(), null)
    }

    /** [url] (the page's, relative or absolute) on [origin]; null when empty or leaving that origin. */
    internal fun onOrigin(origin: String, url: String): String? = runCatching {
        val base = java.net.URI(origin.trimEnd('/') + "/")
        val to = base.resolve(url)
        to.toString().takeIf { url.isNotEmpty() && to.scheme == "https" && to.rawAuthority == base.rawAuthority }
    }.getOrNull()

    /** [launch] turned into the tap of notification [id]: reaches the running activity, and names the page to open. */
    internal fun tapIntent(ctx: Context, launch: Intent, id: Int, url: String?): Intent {
        launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_CLICK, id)
        if (url != null) {
            ctx.getSharedPreferences(URLS, Context.MODE_PRIVATE).edit().putString(url.hashCode().toString(), url).apply()
            launch.putExtra(EXTRA_URL, url.hashCode())
        }
        return launch
    }

    fun permission(ctx: Context): String = when {
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled() -> "granted"
        ctx.getSharedPreferences(ASKED, Context.MODE_PRIVATE).getBoolean(ASKED, false) -> "denied"
        else -> "default"
    }

    internal fun onMessage(ctx: Context, view: WebView, data: String, reply: JavaScriptReplyProxy?, origin: String = "", ask: () -> Unit) {
        val m = runCatching { JSONObject(data) }.getOrNull() ?: return
        val answer = { reply?.postMessage(JSONObject().put("permission", permission(ctx)).toString()) }
        when (m.optString("type")) {
            "query" -> answer()
            "request" -> {
                if (permission(ctx) == "granted") {
                    answer()
                } else {
                    ask()
                    ctx.getSharedPreferences(ASKED, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
                    // answered once it is granted on the Permissions page, else after two minutes with what holds then
                    fun poll(left: Int) {
                        view.postDelayed({ if (left > 0 && permission(ctx) != "granted") poll(left - 1) else answer() }, 1000)
                    }
                    poll(120)
                }
            }
            "show" -> show(ctx, m, onOrigin(origin, m.optString("url")))
            "close" -> ctx.getSystemService(NotificationManager::class.java).cancel(key(m), 0)
        }
    }

    private fun key(m: JSONObject) = m.optString("tag").ifEmpty { "web-${m.optInt("id")}" }

    internal fun show(ctx: Context, m: JSONObject, url: String? = null) {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Web notifications", NotificationManager.IMPORTANCE_DEFAULT))
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { tapIntent(ctx, it, m.optInt("id"), url) }
        val notification = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(ctx.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setContentTitle(m.optString("title"))
            .setContentText(m.optString("body"))
            .setAutoCancel(true)
            .setOnlyAlertOnce(m.optBoolean("silent"))
        if (open != null) notification.setContentIntent(PendingIntent.getActivity(ctx, "${m.optInt("id")} $url".hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        manager.notify(key(m), 0, notification.build())
    }

    /** The page's `Notification`, only where the WebView has none. */
    fun script(permission: String): String = """
        (function(){
        if (window.Notification || !window.$BRIDGE) return;
        var state = '$permission', waiting = [], shown = {}, seq = 0;
        var send = function(m){ $BRIDGE.postMessage(JSON.stringify(m)); };
        function N(title, options){
          options = options || {};
          this.title = String(title); this.body = String(options.body || ''); this.tag = String(options.tag || '');
          this.onclick = this.onclose = this.onerror = this.onshow = null;
          this.id = ++seq; shown[this.id] = this;
          var urls = window.__c3NotifyUrls || {}, key = this.title + '\n' + this.body, url = urls[key] || '';
          delete urls[key];
          send({type:'show', id:this.id, title:this.title, body:this.body, tag:this.tag, silent:!!options.silent, url:url});
        }
        N.prototype.close = function(){ send({type:'close', id:this.id, tag:this.tag}); };
        N.prototype.addEventListener = function(type, fn){ this['on' + type] = fn; };
        N.prototype.removeEventListener = function(type){ this['on' + type] = null; };
        Object.defineProperty(N, 'permission', {get: function(){ return state; }});
        N.requestPermission = function(cb){
          return new Promise(function(done){
            waiting.push(function(p){ if (cb) cb(p); done(p); });
            send({type:'request'});
          });
        };
        var hear = function(m){
          if (m.permission) { state = m.permission; waiting.splice(0).forEach(function(f){ f(state); }); }
          var n = m.click && shown[m.click];
          if (n && n.onclick) { window.focus(); n.onclick({target:n, preventDefault:function(){}}); }
        };
        $BRIDGE.onmessage = function(e){ hear(JSON.parse(e.data)); };
        window.__c3Notify = hear;
        window.Notification = N;
        send({type:'query'});
        })();
    """.trimIndent()
}
