package com.actuallysmarthome.lights

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.actuallysmarthome.lights.ui.AppTheme
import com.actuallysmarthome.lights.ui.HomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme { HomeScreen(hub) }
        }
    }

    override fun onStart() {
        super.onStart()
        hub.onForeground() // connect straight to the lights while the app is visible
    }

    override fun onStop() {
        hub.onBackground() // and let go of them when it isn't (unless theatre mode is on)
        super.onStop()
    }
}
