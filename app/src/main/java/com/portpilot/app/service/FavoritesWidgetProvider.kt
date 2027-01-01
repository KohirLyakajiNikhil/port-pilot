package com.portpilot.app.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.portpilot.app.MainActivity
import com.portpilot.app.R
import com.portpilot.app.data.Connection
import com.portpilot.app.data.ConnectionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
            views.setTextViewText(
                R.id.widget_title,
                if (favorites.isEmpty()) "Port Pilot · no favorites yet" else "Port Pilot · tap to connect"
            )
            itemIds.forEachIndexed { index, viewId ->
                val conn = favorites.getOrNull(index)
                if (conn == null) {
                    views.setViewVisibility(viewId, View.GONE)
                } else {
                    views.setViewVisibility(viewId, View.VISIBLE)
                    views.setTextViewText(viewId, "${conn.name} · ${conn.host}")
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
                    views.setOnClickPendingIntent(viewId, pendingIntent)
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
    @Volatile
    var pendingConnectionId: String? = null
}
