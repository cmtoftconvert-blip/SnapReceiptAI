package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ads.AdConfig
import com.example.core.security.configureAppCheck
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import com.example.navigation.SnapReceiptNavGraph
import com.example.ui.theme.SnapReceiptTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure Firebase App Check BEFORE any Firebase AI or Compose initialization
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        val appContainer = (application as SnapReceiptApplication).container

        setContent {
            val settings by appContainer.settingsDataStore.settingsFlow
                .collectAsStateWithLifecycle(initialValue = UserSettings())

            LaunchedEffect(settings.adsRemoved) {
                AdConfig.initialize(applicationContext, settings.adsRemoved)
            }

            SnapReceiptTheme(
                darkTheme = settings.themeMode == ThemeMode.DARK,
                useSystemTheme = settings.themeMode == ThemeMode.SYSTEM
            ) {
                SnapReceiptNavGraph(container = appContainer)
            }
        }
    }
}
