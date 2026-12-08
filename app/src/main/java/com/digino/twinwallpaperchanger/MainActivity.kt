package com.digino.twinwallpaperchanger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.digino.twinwallpaperchanger.ui.AppRoot
import com.digino.twinwallpaperchanger.ui.theme.AutoWallpaperTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AutoWallpaperTheme {
                AppRoot()
            }
        }
    }
}
