package com.portpilot.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.portpilot.app.MainActivity
import com.portpilot.app.R

/**
 * Keeps SSH sessions (and any active tunnels) alive while Port Pilot is in the background.
 */
class SshService : Service() {

    private lateinit var connectionManager: SshConnectionManager
    private val notificationId = 1001
    private val channelId = "port_pilot_ssh"

    override fun onCreate() {
        super.onCreate()
        connectionManager = SshConnectionManager.getInstance(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_FOREGROUND -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_DISCONNECT_ALL -> {
                connectionManager.getConnectedConnectionIds().forEach { connectionManager.disconnect(it) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> startForegroundWithNotification()
        }
        return START_STICKY
    }

    private fun startForegroundWithNotification() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnectIntent = Intent(this, SshService::class.java).apply {
            action = ACTION_DISCONNECT_ALL
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val sessionCount = runCatching { connectionManager.getConnectedConnectionIds().size }.getOrDefault(0)
        val contentText = if (sessionCount > 0) {
            "$sessionCount session(s) alive · ${getString(R.string.notification_tap_to_return)}"
        } else {
            getString(R.string.notification_tap_to_return)
        }

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notification_ssh)
            .setContentTitle(getString(R.string.notification_active_connection))
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    0,
                    getString(R.string.notification_disconnect_all),
                    disconnectPendingIntent
                ).build()
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

        startForeground(notificationId, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                getString(R.string.channel_ssh),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        connectionManager.getConnectedConnectionIds().forEach { connectionManager.disconnect(it) }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_START_FOREGROUND = "com.portpilot.app.action.START_FOREGROUND"
        const val ACTION_STOP_FOREGROUND = "com.portpilot.app.action.STOP_FOREGROUND"
        const val ACTION_DISCONNECT_ALL = "com.portpilot.app.action.DISCONNECT_ALL"
    }
}
