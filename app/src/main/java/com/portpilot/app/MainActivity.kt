package com.portpilot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.portpilot.app.ui.AppRoot
import com.portpilot.app.ui.PortPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PortPilotTheme(themeSetting = "System") {
                AppRoot()
            }
        }
    }
}
