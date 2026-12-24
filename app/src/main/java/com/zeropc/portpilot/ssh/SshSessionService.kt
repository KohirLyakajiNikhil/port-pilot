package com.zeropc.portpilot.ssh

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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zeropc.portpilot.MainActivity
import com.zeropc.portpilot.PortPilotApp
import com.zeropc.portpilot.R

/**
 * Foreground service that keeps the process alive (and therefore the SSH
 * sockets, SFTP channels and port forwards) while the user switches apps.
 * It does no polling and shows an ongoing notification with a one-tap
 * "Disconnect all" action.
 */
class SshSessionService : Service() {

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP_ALL) {
            val app = application as? PortPilotApp
            app?.container?.sshManager?.disconnectAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        val running = (application as? PortPilotApp)?.container?.sshManager?.runningSessions().orEmpty()
        if (running.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val existing = nm?.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Active SSH sessions",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Keeps SSH, SFTP and port-forwarding sessions alive in the background."
                    setShowBadge(false)
                }
                nm?.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val running = (application as? PortPilotApp)?.container?.sshManager?.runningSessions().orEmpty()
        val title: String
        val text: String
        if (running.isEmpty()) {
            title = "No active sessions"
            text = "Port Pilot is disconnecting."
        } else if (running.size == 1) {
            val s = running.first()
            title = if (s.state == SessionState.CONNECTED) "SSH connected · ${s.hostName}" else "Connecting · ${s.hostName}"
            text = "${s.username}@${s.host}:${s.port}"
        } else {
            val connected = running.count { it.state == SessionState.CONNECTED }
            title = "$connected SSH session${if (connected == 1) "" else "s"} active"
            text = running.joinToString(" · ") { it.hostName }
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(this, 0, openIntent, openFlags)

        val stopIntent = Intent(this, SshSessionService::class.java).setAction(ACTION_STOP_ALL)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, openFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_portpilot)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Disconnect all", stopPending)
            .build()
    }

    companion object {
        private const val TAG = "PortPilotSvc"
        private const val CHANNEL_ID = "portpilot_sessions"
        private const val NOTIF_ID = 4101
        const val ACTION_SYNC = "com.zeropc.portpilot.SYNC"
        const val ACTION_STOP_ALL = "com.zeropc.portpilot.STOP_ALL"

        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Keep the foreground service in sync with SshManager. Call on the main
         * thread or from a background state callback; it is exception-safe.
         */
        fun sync(context: Context) {
            val appContext = context.applicationContext
            val app = appContext as? PortPilotApp ?: return
            val running = app.container.sshManager.runningSessions()
            val serviceIntent = Intent(appContext, SshSessionService::class.java).setAction(ACTION_SYNC)
            try {
                if (running.isEmpty()) {
                    if (isRunning) appContext.stopService(Intent(appContext, SshSessionService::class.java))
                } else if (isRunning) {
                    appContext.startService(serviceIntent)
                } else {
                    ContextCompat.startForegroundService(appContext, serviceIntent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not sync session service: ${e.message}")
            }
        }
    }
}
