package com.diegonmarcos.cloudinbox

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.diegonmarcos.superapp.perms.PermsGate

private const val TAG = "cloudinbox-call"
private const val CHANNEL = "calls"
private const val RINGING_ID = 0x2499
private const val LIVE_ID = 0x249A
private const val WHAT = "what"

private fun callNote(context: Context, title: String, channel: String, importance: Int): Notification {
    NotificationManagerCompat.from(context)
        .createNotificationChannel(NotificationChannelCompat.Builder(channel, importance).setName("Calls").build())
    val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    return NotificationCompat.Builder(context, channel)
        .setSmallIcon(context.applicationInfo.icon)
        .setContentTitle(title)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(open)
        .setOngoing(true)
        .build()
}

/** #2498 the phone's side of a call: the microphone grant, the ring, and the foreground service that keeps a live one running. */
internal class AndroidCalls(private val context: Context) : CallDoor {
    private var ringtone: Ringtone? = null
    private var live = false

    /** Without the grant, this app's Perms page opens on the microphone row (the fleet's one place that asks). */
    override suspend fun microphone(): Boolean {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) PermsGate.grant(context, PermsGate.check(context, listOf("microphone")), "calls")
        return granted
    }

    override fun open(candidate: (Candidate) -> Unit, link: (Link) -> Unit): CallMedia = WebRtcMedia(context, candidate, link)

    override fun show(call: Call?) {
        ring(call?.takeIf { it.phase == CallPhase.RINGING })
        val talking = call != null && call.phase != CallPhase.RINGING
        if (talking) {
            val intent = Intent(context, CallService::class.java).putExtra(WHAT, "Call with " + call?.name)
            runCatching { ContextCompat.startForegroundService(context, intent) }.onFailure { Log.w(TAG, "call service not started", it) }
        } else if (live) {
            context.stopService(Intent(context, CallService::class.java))
        }
        live = talking
    }

    private fun ring(call: Call?) {
        val manager = NotificationManagerCompat.from(context)
        if (call == null) {
            ringtone?.stop()
            ringtone = null
            manager.cancel(RINGING_ID)
        } else if (ringtone == null) {
            ringtone = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
            try {
                manager.notify(RINGING_ID, callNote(context, "Incoming call from " + call.name, "calls_ringing", NotificationManagerCompat.IMPORTANCE_HIGH))
            } catch (e: SecurityException) {
                Log.w(TAG, "notifications are not allowed", e)
            }
        }
    }
}

/** Holds the process and the microphone while a call is live, also with the screen elsewhere. */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = callNote(this, intent?.getStringExtra(WHAT) ?: "Call", CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(LIVE_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(LIVE_ID, note)
        }.onFailure {
            Log.w(TAG, "cannot run in the foreground", it)
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
