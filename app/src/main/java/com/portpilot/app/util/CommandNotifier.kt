package com.portpilot.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.portpilot.app.MainActivity
import com.portpilot.app.R

/**
 * Posts "command finished" notifications for long-running commands that
 * complete while the app is in the background. Requires the POST_NOTIFICATIONS
 * runtime permission on Android 13+ (requested by the Settings toggle).
 */
object CommandNotifier {

    private const val CHANNEL_ID = "portpilot_command_results"
    private const val CHANNEL_NAME = "Command results"

    fun notificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun notifyCommandFinished(context: Context, command: String, output: String) {
        if (!notificationsEnabled(context)) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT)
                    )
                }
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                context,
                1002,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val preview = output.lineSequence().firstOrNull { it.isNotBlank() }?.take(140) ?: "(no output)"
            val bigText = "$command\n→ $preview"
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_terminal)
                .setContentTitle("Command finished")
                .setContentText(preview)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            NotificationManagerCompat.from(context).notify(command.hashCode(), notification)
        }
    }
}
