package com.nuladev.speedtest

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.start(this)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent {
            AppTheme {
                // Status bar icons follow the app's own theme, not only the phone's
                val dark = isDark()
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                AppScreen()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        App.visible = true
        App.returned()
    }

    override fun onStop() {
        super.onStop()
        App.visible = false
        // Leaving the app stops a running test, so it can't use data in the background
        if (!isChangingConfigurations) App.stopTest()
    }
}
