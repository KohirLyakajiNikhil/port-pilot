package com.portpilot.app.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.portpilot.app.MainActivity
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Home-screen widget listing up to four favorite hosts with one-tap connect.
 * Tapping a host launches MainActivity with [EXTRA_CONNECT_ID]; AppRoot picks
 * it up via [WidgetLauncher] and starts the session.
 */
class FavoritesWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // goAsync() lets the coroutine finish after onUpdate returns.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateAll(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_CONNECT_ID = "com.portpilot.app.widget.EXTRA_CONNECT_ID"
        const val MAX_ITEMS = 4

        private val itemIds = listOf(
            R.id.widget_item_0, R.id.widget_item_1, R.id.widget_item_2, R.id.widget_item_3
        )

        suspend fun updateAll(context: Context, manager: AppWidgetManager, ids: IntArray) {
            ConnectionRepository.initialize(context)
            val favorites = runCatching { ConnectionRepository.loadConnections() }
                .getOrDefault(emptyList())
                .filter { it.isFavorite }
                .take(MAX_ITEMS)
            val views = buildViews(context, favorites)
            ids.forEach { id -> runCatching { manager.updateAppWidget(id, views) } }
        }

        /** Called from inside the app whenever connections change. */
        fun refreshFromApp(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, FavoritesWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                updateAll(context, manager, ids)
            }
        }

        private fun buildViews(context: Context, favorites: List<Connection>): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_favorites)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                1000,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_open, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_empty, openPendingIntent)

            if (favorites.isEmpty()) {
                views.setTextViewText(R.id.widget_title, "Port Pilot")
                views.setTextViewText(R.id.widget_subtitle, "No favorite hosts yet")
                views.setViewVisibility(R.id.widget_rows, View.GONE)
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                return views
            }

            views.setTextViewText(R.id.widget_title, "Port Pilot")
            views.setTextViewText(R.id.widget_subtitle, "Tap a host to connect")
            views.setViewVisibility(R.id.widget_rows, View.VISIBLE)
            views.setViewVisibility(R.id.widget_empty, View.GONE)

            val nameIds = listOf(
                R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3
            )
            val detailIds = listOf(
                R.id.widget_detail_0, R.id.widget_detail_1, R.id.widget_detail_2, R.id.widget_detail_3
            )
            val actionIds = listOf(
                R.id.widget_action_0, R.id.widget_action_1, R.id.widget_action_2, R.id.widget_action_3
            )
            itemIds.forEachIndexed { index, itemId ->
                val conn = favorites.getOrNull(index)
                if (conn == null) {
                    views.setViewVisibility(itemId, View.GONE)
                } else {
                    views.setViewVisibility(itemId, View.VISIBLE)
                    val connected = runCatching {
                        SshConnectionManager.getInstance(context).isConnected(conn.id)
                    }.getOrDefault(false)
                    views.setTextViewText(nameIds[index], conn.name)
                    views.setTextViewText(
                        detailIds[index],
                        if (connected) "● Connected · ${conn.username}@${conn.host}:${conn.port}"
                        else "${conn.username}@${conn.host}:${conn.port}"
                    )
                    views.setTextColor(
                        detailIds[index],
                        Color.parseColor(if (connected) "#34D399" else "#94A3B8")
                    )
                    views.setTextViewText(actionIds[index], if (connected) "Open" else "Connect")
                    views.setTextColor(
                        actionIds[index],
                        Color.parseColor(if (connected) "#34D399" else "#A5B4FC")
                    )
                    val intent = Intent(context, MainActivity::class.java).apply {
                        putExtra(EXTRA_CONNECT_ID, conn.id)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    val pendingIntent = PendingIntent.getActivity(
                        context,
                        index,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(itemId, pendingIntent)
                }
            }
            return views
        }
    }
}

/**
 * Bridge from widget tap intents to the app: MainActivity stores the requested
 * connection id here, AppRoot observes it and connects once the host list is
 * loaded.
 */
object WidgetLauncher {
    private val _pendingConnectionId = MutableStateFlow<String?>(null)
    val pendingConnectionId: StateFlow<String?> = _pendingConnectionId.asStateFlow()

    /** Called from MainActivity for every widget tap (cold start and onNewIntent). */
    fun requestConnect(connectionId: String) {
        _pendingConnectionId.value = connectionId
    }

    /** Clears the pending request once AppRoot has handled it. */
    fun consume() {
        _pendingConnectionId.value = null
    }
}
