package com.zeropc.portpilot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeropc.portpilot.data.ThemeMode
import com.zeropc.portpilot.ui.AppRoot
import com.zeropc.portpilot.ui.PortPilotTheme

class MainActivity : ComponentActivity() {
    private val vm: PortPilotViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode by vm.themeMode.collectAsStateWithLifecycle()
            val dark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            PortPilotTheme(darkTheme = dark) {
                AppRoot(vm)
            }
        }
    }
}
