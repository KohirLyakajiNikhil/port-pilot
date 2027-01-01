package com.portpilot.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.portpilot.app.service.WidgetLauncher
import com.portpilot.app.ui.AppRoot
import com.portpilot.app.ui.PortPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Catch uncaught exceptions from background threads (e.g. port forwarding threads)
        // so a tunnel thread failure doesn't crash the whole app.
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            // Log and swallow — app stays alive, tunnel simply stops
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
        WidgetLauncher.pendingConnectionId = connectionId
    }
}
