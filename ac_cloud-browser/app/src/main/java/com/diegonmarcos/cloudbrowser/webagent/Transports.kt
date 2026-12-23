package com.diegonmarcos.cloudbrowser.webagent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.MotionEvent
import android.webkit.WebView
import com.diegonmarcos.superapp.headless.CdpPolicy
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal fun <T> onMain(f: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return f()
    val out = AtomicReference<Result<T>>()
    val latch = CountDownLatch(1)
    Handler(Looper.getMainLooper()).post { out.set(runCatching(f)); latch.countDown() }
    if (!latch.await(20, TimeUnit.SECONDS)) throw Refused("main thread busy")
    return out.get().getOrThrow()
}

/** The function-body form both transports evaluate: the value or the thrown message, as one JSON string. */
internal fun wrapJs(body: String) = "(function(){try{return JSON.stringify({v:(function(){$body})()})}catch(e){return JSON.stringify({e:String(e)})}})()"
internal fun unwrapJs(json: String?): Any? {
    val o = JSONObject(json ?: "{}")
    if (o.has("e")) throw Refused(o.getString("e"))
    return o.opt("v").takeIf { it != JSONObject.NULL }
}

/** Open Dive: the session's own WebView, driven in-process. No DevTools, no accessibility permission, nothing outside this view. */
class InProcessTransport(private val view: WebView) : WebTransport {
    override fun eval(body: String): Any? {
        val box = AtomicReference<String?>()
        val latch = CountDownLatch(1)
        onMain { view.evaluateJavascript(wrapJs(body)) { box.set(it); latch.countDown() } }
        if (!latch.await(20, TimeUnit.SECONDS)) throw Refused("the page script timed out")
        // evaluateJavascript encodes the returned string once more
        return unwrapJs(JSONTokener(box.get() ?: "null").nextValue() as? String)
    }

    override fun tap(x: Double, y: Double) {
        val inner = (eval("return window.innerWidth") as? Number)?.toDouble() ?: 0.0
        onMain {
            val k = if (inner > 0) view.width / inner else view.resources.displayMetrics.density.toDouble()
            val down = SystemClock.uptimeMillis()
            for ((action, at) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 40)) {
                val e = MotionEvent.obtain(down, at, action, (x * k).toFloat(), (y * k).toFloat(), 0)
                view.dispatchTouchEvent(e); e.recycle()
            }
        }
        Thread.sleep(150)
    }

    override fun type(selector: String, text: String) {
        eval("var e=document.querySelector(${JSONObject.quote(selector)});if(!e)throw new Error('no such element');e.focus();" +
            "if(e.isContentEditable){e.textContent=${JSONObject.quote(text)}}else{var p=e instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:" +
            "e instanceof HTMLSelectElement?HTMLSelectElement.prototype:HTMLInputElement.prototype;" +
            "Object.getOwnPropertyDescriptor(p,'value').set.call(e,${JSONObject.quote(text)})}" +
            "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return true")
    }

    override fun navigate(url: String) { onMain { view.loadUrl(url) } }

    override fun screenshot(): String = onMain {
        val w = view.width.coerceAtLeast(1); val h = view.height.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w / 2, h / 2, Bitmap.Config.RGB_565)
        Canvas(bmp).apply { scale(0.5f, 0.5f); view.draw(this) }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 50, out)
        bmp.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

/**
 * Browser Use / WebBrain: the same page over the DevTools protocol, on THIS process's `webview_devtools_remote_<pid>` abstract socket
 * (no TCP port, nothing off the phone). [marker] is a value written into the session's page, so the right target is picked.
 */
class CdpTransport(marker: String, pid: Int = android.os.Process.myPid()) : WebTransport, AutoCloseable {
    private val name = CdpPolicy.socketName(pid)
    private var socket: LocalSocket? = null
    private val session: CdpSession

    init { session = attach(marker) }

    private fun connect(): LocalSocket {
        val end = SystemClock.uptimeMillis() + 5_000
        while (true) {
            val s = LocalSocket()
            try {
                s.connect(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT)); s.soTimeout = 20_000
                return s
            } catch (e: java.io.IOException) {
                runCatching { s.close() }
                if (SystemClock.uptimeMillis() > end) throw Refused("the DevTools socket did not open: ${e.message}")
                Thread.sleep(100)
            }
        }
    }

    private fun attach(marker: String): CdpSession {
        val targets = connect().use { CdpHttp.targets(it.inputStream, it.outputStream) }
        for (i in 0 until targets.length()) {
            val t = targets.getJSONObject(i)
            val ws = t.optString("webSocketDebuggerUrl")
            if (t.optString("type") != "page" || ws.isEmpty()) continue
            val s = connect()
            val found = runCatching {
                CdpHttp.upgrade(s.inputStream, s.outputStream, ws.substring(ws.indexOf("/devtools/")))
                CdpSession(s.inputStream, s.outputStream).takeIf {
                    it.call("Runtime.evaluate", JSONObject().put("expression", "window.__cloudAgent").put("returnByValue", true))
                        .optJSONObject("result")?.optString("value") == marker
                }
            }.getOrNull()
            if (found != null) { socket = s; return found }
            runCatching { s.close() }
        }
        throw Refused("the agent's page is not among the DevTools targets")
    }

    override fun eval(body: String): Any? = unwrapJs(session.call("Runtime.evaluate", JSONObject().put("expression", wrapJs(body)).put("returnByValue", true))
        .optJSONObject("result")?.optString("value"))

    override fun tap(x: Double, y: Double) {
        for (type in listOf("mousePressed", "mouseReleased")) {
            session.call("Input.dispatchMouseEvent", JSONObject().put("type", type).put("x", x).put("y", y).put("button", "left").put("clickCount", 1))
        }
    }

    override fun type(selector: String, text: String) {
        eval("var e=document.querySelector(${JSONObject.quote(selector)});if(!e)throw new Error('no such element');e.focus();if(e.select)e.select();return true")
        session.call("Input.insertText", JSONObject().put("text", text))
    }

    override fun navigate(url: String) { session.call("Page.navigate", JSONObject().put("url", url)) }

    override fun screenshot(): String = session.call("Page.captureScreenshot", JSONObject().put("format", "jpeg").put("quality", 50)).optString("data")

    override fun close() { runCatching { socket?.close() } }
}
