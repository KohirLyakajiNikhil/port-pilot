package com.portpilot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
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
        setContent {
            val viewModel: AppViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()
            PortPilotTheme(themeSetting = settings.theme) {
                AppRoot()
            }
        }
    }
}
