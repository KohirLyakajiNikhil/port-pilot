package com.portpilot.app

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.portpilot.app.service.WidgetLauncher
import com.portpilot.app.ui.AppRoot
import com.portpilot.app.ui.PortPilotTheme
import com.portpilot.app.util.DebugFileLog

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Catch uncaught exceptions from background threads (e.g. port forwarding threads)
        // so a tunnel thread failure doesn't crash the whole app. Main-thread crashes
        // are recorded in the debug log and then handed to the normal handler.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                DebugFileLog.log(
                    "CRASH on thread '${thread.name}': ${throwable.stackTraceToString()}"
                )
            }
            if (thread == Looper.getMainLooper().thread) {
                previousHandler?.uncaughtException(thread, throwable)
            }
            // Background thread: log and swallow — app stays alive, tunnel simply stops
        }
        handleWidgetIntent(intent)
        setContent {
            val viewModel: AppViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()
            PortPilotTheme(themeSetting = settings.theme) {
                AppRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // singleTop launchMode: widget taps while the app is open arrive here.
        handleWidgetIntent(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        val connectionId = intent?.getStringExtra(
            com.portpilot.app.service.FavoritesWidgetProvider.EXTRA_CONNECT_ID
        ) ?: return
        WidgetLauncher.requestConnect(connectionId)
    }
}
