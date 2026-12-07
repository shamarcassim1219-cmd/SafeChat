package com.shamar.safechat.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shamar.safechat.App
import com.shamar.safechat.R

/** keeps an ongoing call alive (and the microphone/camera allowed) while the app is in the background */
class CallService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val video = intent?.getBooleanExtra("video", false) ?: false
        val screen = intent?.getBooleanExtra("screen", false) ?: false
        var type = 0
        if (Build.VERSION.SDK_INT >= 30) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (video && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (screen) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        try {
            ServiceCompat.startForeground(this, CallNotifications.ONGOING_ID, CallNotifications.ongoing(this), type)
        } catch (_: Exception) { }
        if (screen) CallManager.onScreenServiceReady()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context, video: Boolean, incoming: Boolean, screen: Boolean = false) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, CallService::class.java).putExtra("video", video).putExtra("screen", screen))
            } catch (_: Exception) { }
        }

        /** refresh the ongoing notification text */
        fun update(ctx: Context) {
            if (CallManager.state.value == null) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            try { NotificationManagerCompat.from(ctx).notify(CallNotifications.ONGOING_ID, CallNotifications.ongoing(ctx)) } catch (_: SecurityException) {}
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, CallService::class.java))
            NotificationManagerCompat.from(ctx).cancel(CallNotifications.ONGOING_ID)
        }
    }
}

/** Decline / Hang up buttons on call notifications */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> if (GroupCall.active()) GroupCall.decline() else CallManager.decline()
            ACTION_HANGUP -> if (GroupCall.active()) GroupCall.hangup() else CallManager.hangup()
        }
    }
    companion object {
        const val ACTION_DECLINE = "com.shamar.safechat.DECLINE"
        const val ACTION_HANGUP = "com.shamar.safechat.HANGUP"
    }
}

object CallNotifications {
    const val INCOMING_ID = 7001
    const val ONGOING_ID = 7002
    private const val CH_INCOMING = "calls_incoming"
    private const val CH_ONGOING = "calls_ongoing"

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null) // the call screen plays the ringtone itself
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_ONGOING, "Ongoing calls", NotificationManager.IMPORTANCE_LOW))
    }

    private fun screen(ctx: Context, action: String?): PendingIntent {
        val i = Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (action != null) i.putExtra("action", action)
        return PendingIntent.getActivity(ctx, action.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun broadcast(ctx: Context, action: String) = PendingIntent.getBroadcast(
        ctx, action.hashCode(), Intent(ctx, CallActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** heads-up notification that opens the full-screen ringing screen, even on the lock screen */
    fun showIncoming(ctx: Context, s: CallManager.State) {
        channels(ctx)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            // no notification permission: open the call screen directly if we can
            runCatching { ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        val n = NotificationCompat.Builder(ctx, CH_INCOMING)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(s.name)
            .setContentText(if (s.video) "Incoming video call" else "Incoming voice call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(screen(ctx, null), true)
            .setContentIntent(screen(ctx, null))
            .addAction(0, "Decline", broadcast(ctx, CallActionReceiver.ACTION_DECLINE))
            .addAction(0, "Accept", screen(ctx, "accept"))
            .build()
        try { NotificationManagerCompat.from(ctx).notify(INCOMING_ID, n) } catch (_: SecurityException) {}
    }

    fun cancelIncoming(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(INCOMING_ID)

    fun ongoing(ctx: Context): Notification {
        channels(ctx)
        val s = CallManager.state.value
        val text = when (s?.phase) {
            CallManager.Phase.RECONNECTING -> "Reconnecting…"
            CallManager.Phase.CONNECTED -> if (s.video) "Ongoing video call" else "Ongoing voice call"
            else -> "Calling…"
        }
        return NotificationCompat.Builder(ctx, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(s?.name ?: "SafeChat call")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setUsesChronometer(s?.connectedAt?.let { it > 0 } == true)
            .setWhen(s?.connectedAt?.takeIf { it > 0 } ?: System.currentTimeMillis())
            .setContentIntent(screen(ctx, null))
            .addAction(0, "Hang up", broadcast(ctx, CallActionReceiver.ACTION_HANGUP))
            .build()
    }

    @Suppress("unused") private val ringAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
}
