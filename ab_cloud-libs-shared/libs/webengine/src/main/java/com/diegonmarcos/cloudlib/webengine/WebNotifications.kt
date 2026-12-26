package com.diegonmarcos.cloudlib.webengine

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * #2457 a WebView has no `Notification` API, so a web app (Cloud Chat) says the browser does not support notifications. The page
 * gets one whose notifications are Android's, on the given origins only; permission is the app's notification permission.
 */
object WebNotifications {
    const val BRIDGE = "c3Notify"
    const val EXTRA_CLICK = "c3.notify"
    private const val CHANNEL = "web"
    private const val ASKED = "c3_web_notifications_asked"

    fun attach(web: WebView, origins: Set<String>, activity: () -> Activity?) {
        if (origins.isEmpty() || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val ctx = web.context.applicationContext
        WebViewCompat.addWebMessageListener(web, BRIDGE, origins) { view, message, _, isMainFrame, reply ->
            if (isMainFrame) onMessage(ctx, view, message.data.orEmpty(), reply, activity)
        }
        WebViewCompat.addDocumentStartJavaScript(web, script(permission(ctx)), origins)
    }

    /** The tap on a notification, handed back to the page's own onclick. */
    fun clicked(web: WebView, intent: Intent?) {
        val id = intent?.getIntExtra(EXTRA_CLICK, 0) ?: 0
        if (id > 0) web.evaluateJavascript("window.__c3Notify&&__c3Notify({click:$id})", null)
    }

    fun permission(ctx: Context): String = when {
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled() -> "granted"
        ctx.getSharedPreferences(ASKED, Context.MODE_PRIVATE).getBoolean(ASKED, false) -> "denied"
        else -> "default"
    }

    internal fun onMessage(ctx: Context, view: WebView, data: String, reply: JavaScriptReplyProxy?, activity: () -> Activity?) {
        val m = runCatching { JSONObject(data) }.getOrNull() ?: return
        val answer = { reply?.postMessage(JSONObject().put("permission", permission(ctx)).toString()) }
        when (m.optString("type")) {
            "query" -> answer()
            "request" -> {
                val host = activity()
                if (permission(ctx) == "granted" || host == null || Build.VERSION.SDK_INT < 33) {
                    answer()
                } else {
                    host.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2457)
                    ctx.getSharedPreferences(ASKED, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
                    // answered when the system dialog is gone: the window has its focus back
                    fun poll(left: Int) {
                        view.postDelayed({ if (left > 0 && !host.hasWindowFocus()) poll(left - 1) else answer() }, 500)
                    }
                    poll(120)
                }
            }
            "show" -> show(ctx, m)
            "close" -> ctx.getSystemService(NotificationManager::class.java).cancel(key(m), 0)
        }
    }

    private fun key(m: JSONObject) = m.optString("tag").ifEmpty { "web-${m.optInt("id")}" }

    internal fun show(ctx: Context, m: JSONObject) {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Web notifications", NotificationManager.IMPORTANCE_DEFAULT))
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.putExtra(EXTRA_CLICK, m.optInt("id"))
        val notification = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(ctx.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setContentTitle(m.optString("title"))
            .setContentText(m.optString("body"))
            .setAutoCancel(true)
            .setOnlyAlertOnce(m.optBoolean("silent"))
        if (open != null) notification.setContentIntent(PendingIntent.getActivity(ctx, m.optInt("id"), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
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
          send({type:'show', id:this.id, title:this.title, body:this.body, tag:this.tag, silent:!!options.silent});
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
