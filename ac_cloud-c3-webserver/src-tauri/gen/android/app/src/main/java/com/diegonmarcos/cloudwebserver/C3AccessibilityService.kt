package com.diegonmarcos.cloudwebserver

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * #2277 the no-adb screen capture and input of the mesh tools. It lives in this app because the mesh MCP does (same process, no IPC).
 * Calls come from a server thread ([A11yBridge]) and block it until Android answers. While it is enabled and the app's switch is on,
 * a notification says so.
 */
class C3AccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        indicate(this)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        drop()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        drop()
        super.onDestroy()
    }

    private fun drop() {
        if (instance !== this) return
        instance = null
        indicate(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** The screen as base64, scaled; `{ok:false, error}` when Android refuses. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun screenshot(scale: Double, quality: Int, png: Boolean): JSONObject {
        var shot = capture()
        // Android allows one capture a second: wait out the interval once
        if (shot.second == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            Thread.sleep(1100)
            shot = capture()
        }
        val full = shot.first ?: return failed("Android refused the screenshot (error ${shot.second})")
        val w = (full.width * scale).toInt().coerceAtLeast(1)
        val h = (full.height * scale).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(full, w, h, true)
        val out = ByteArrayOutputStream()
        small.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, out)
        return JSONObject().put("ok", true).put("mime", if (png) "image/png" else "image/jpeg")
            .put("data", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
            .put("width", full.width).put("height", full.height).put("image_width", w).put("image_height", h)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun capture(): Pair<Bitmap?, Int> {
        val done = CountDownLatch(1)
        var bitmap: Bitmap? = null
        var error = -1
        takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                val buffer = screenshot.hardwareBuffer
                bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                buffer.close()
                done.countDown()
            }

            override fun onFailure(errorCode: Int) {
                error = errorCode
                done.countDown()
            }
        })
        done.await(8, TimeUnit.SECONDS)
        return bitmap to error
    }

    /** A tap, long press or swipe in screen pixels. */
    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): JSONObject {
        val path = Path().apply {
            moveTo(x1, y1)
            if (x1 != x2 || y1 != y2) lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        val done = CountDownLatch(1)
        var completed = false
        val sent = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                completed = true
                done.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) = done.countDown()
        }, Handler(Looper.getMainLooper()))
        if (sent) done.await(ms + 3000, TimeUnit.MILLISECONDS)
        return if (completed) JSONObject().put("ok", true) else failed("the gesture was not performed")
    }

    fun global(name: String): JSONObject {
        val action = when (name) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            else -> return failed("unknown action $name")
        }
        return if (performGlobalAction(action)) JSONObject().put("ok", true) else failed("Android refused $name")
    }

    /** Sets the focused field's content to [text] (it replaces what is there). Password fields are refused. */
    fun type(text: String): JSONObject {
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return failed("no text field has the input focus")
        if (node.isPassword) return failed("password fields are refused")
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) JSONObject().put("ok", true) else failed("the field refused the text")
    }

    companion object {
        /** Non-null only while Android has the service bound, which is only while it is enabled. */
        @Volatile
        var instance: C3AccessibilityService? = null
            private set

        private const val CHANNEL = "c3_agent_access"
        private const val NOTIFICATION_ID = 2277
        private val worker = Executors.newSingleThreadExecutor()

        fun failed(why: String): JSONObject = JSONObject().put("ok", false).put("error", why)

        /** The visible indicator: up exactly while the service is bound and the app's switch is on. */
        fun indicate(ctx: Context) {
            val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (instance == null || !A11yBridge.allowed(ctx)) {
                manager.cancel(NOTIFICATION_ID)
                return
            }
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Agent access", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(
                ctx, NOTIFICATION_ID, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val note = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Agent access is ON")
                .setContentText("Mesh agents can see and control this screen. Configs > Server to turn off.")
                .setContentIntent(open).setOngoing(true).build()
            runCatching { manager.notify(NOTIFICATION_ID, note) }
        }
    }
}
