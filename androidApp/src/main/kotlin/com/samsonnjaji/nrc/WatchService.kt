package com.samsonnjaji.nrc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Keeps the app connected while it is not on screen. The console itself does the watching. */
class WatchService : Service() {
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification(WATCHING, "Watching ${intent?.getStringExtra(ROBOT) ?: "your robot"}", "NRC tells you when something is wrong.")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(1, notification)
        if (awake == null) {
            // Without it the processor sleeps with the screen, and a lost connection would go unnoticed.
            awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nrc:watch").apply { acquire() }
        }
        // After the system ends the app there is no console to watch with, so do not come back empty.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        awake?.release()
        super.onDestroy()
    }

    companion object {
        private const val WATCHING = "watching"
        private const val ALERTS = "alerts"
        private const val ROBOT = "robot"

        fun start(context: Context, robotId: String) {
            val service = Intent(context, WatchService::class.java).putExtra(ROBOT, robotId)
            context.startForegroundService(service)
        }

        fun alert(context: Context, title: String, detail: String) {
            // The same problem replaces its own older notification.
            context.getSystemService(NotificationManager::class.java)
                .notify(title, 2, context.notification(ALERTS, title, detail).setAutoCancel(true).build())
        }

        private fun Context.notification(channel: String, title: String, text: String): Notification.Builder {
            getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(
                    NotificationChannel(WATCHING, "Watching a robot", NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(ALERTS, "Robot alerts", NotificationManager.IMPORTANCE_HIGH)
                )
            )
            val open = PendingIntent.getActivity(
                this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE
            )
            return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text).setContentIntent(open)
        }
    }
}
