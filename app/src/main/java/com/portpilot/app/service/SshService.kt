package com.portpilot.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.portpilot.app.MainActivity
import com.portpilot.app.R

/**
 * Keeps SSH sessions (and any active tunnels) alive while Port Pilot is in the background.
 *
 * The foreground notification is kept in sync with the real session count: when
 * the last session is disconnected (in-app, from the notification action, or
 * after a failed connection) the service stops and the notification is removed.
 */
class SshService : Service() {

    private lateinit var connectionManager: SshConnectionManager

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
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT_ALL -> {
                connectionManager.getConnectedConnectionIds().forEach { connectionManager.disconnect(it) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                notificationManager().cancel(NOTIFICATION_ID)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val count = runCatching { connectionManager.getConnectedConnectionIds().size }.getOrDefault(0)
                if (count <= 0) {
                    // A startForegroundService() call always requires a
                    // startForeground() within the timeout, even when there is
                    // nothing to keep alive. Satisfy that contract with a brief
                    // notification and then stop — otherwise Android kills the
                    // app with RemoteServiceException.
                    runCatching { startForeground(NOTIFICATION_ID, buildNotification(this, 0)) }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    notificationManager().cancel(NOTIFICATION_ID)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification() {
        val sessionCount = runCatching { connectionManager.getConnectedConnectionIds().size }.getOrDefault(0)
        if (sessionCount <= 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            notificationManager().cancel(NOTIFICATION_ID)
            stopSelf()
            return
        }
        startForeground(NOTIFICATION_ID, buildNotification(this, sessionCount))
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_ssh),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            notificationManager().createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { notificationManager().cancel(NOTIFICATION_ID) }
        connectionManager.getConnectedConnectionIds().forEach { connectionManager.disconnect(it) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_FOREGROUND = "com.portpilot.app.action.START_FOREGROUND"
        const val ACTION_STOP_FOREGROUND = "com.portpilot.app.action.STOP_FOREGROUND"
        const val ACTION_DISCONNECT_ALL = "com.portpilot.app.action.DISCONNECT_ALL"

        private const val CHANNEL_ID = "port_pilot_ssh"
        private const val NOTIFICATION_ID = 1001

        /** Starts (or restarts) the foreground service for an active SSH session. */
        fun requestStart(context: Context) {
            val count = runCatching {
                SshConnectionManager.getInstance(context).getConnectedConnectionIds().size
            }.getOrDefault(0)
            if (count <= 0) {
                sync(context)
                return
            }
            val intent = Intent(context, SshService::class.java).apply {
                action = ACTION_START_FOREGROUND
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /**
         * Reconciles the service + notification with the currently connected
         * sessions: updates the count when sessions change and removes the
         * notification entirely when no sessions remain.
         */
        fun sync(context: Context) {
            val count = runCatching {
                SshConnectionManager.getInstance(context).getConnectedConnectionIds().size
            }.getOrDefault(0)
            if (count <= 0) {
                runCatching { context.stopService(Intent(context, SshService::class.java)) }
                runCatching {
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
                }
            } else {
                val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                if (canPost) {
                    runCatching {
                        NotificationManagerCompat.from(context)
                            .notify(NOTIFICATION_ID, buildNotification(context, count))
                    }
                }
            }
        }

        private fun buildNotification(context: Context, sessionCount: Int): Notification {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val disconnectIntent = Intent(context, SshService::class.java).apply {
                action = ACTION_DISCONNECT_ALL
            }
            val disconnectPendingIntent = PendingIntent.getService(
                context,
                1,
                disconnectIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val contentText = if (sessionCount > 0) {
                context.getString(R.string.notification_sessions_alive, sessionCount)
            } else {
                context.getString(R.string.notification_tap_to_return)
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_ssh)
                .setContentTitle(context.getString(R.string.notification_active_connection))
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .addAction(
                    NotificationCompat.Action.Builder(
                        0,
                        context.getString(R.string.notification_disconnect_all),
                        disconnectPendingIntent
                    ).build()
                )
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
        }
    }
}
