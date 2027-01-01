package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.core.security.configureAppCheck
import com.example.core.security.installReleaseAppCheckProvider
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import com.example.navigation.SnapReceiptNavGraph
import com.example.ui.theme.SnapReceiptTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Initialize FirebaseApp synchronously (and debug App Check when DEBUG);
        // defer release reCAPTCHA App Check off the main launch path so devices
        // without Google Play Services (e.g., Fire OS) always render UI immediately.
        configureAppCheck(this, intent, installReleaseProvider = false)
        enableEdgeToEdge()

        val appContainer = (application as SnapReceiptApplication).container

        setContent {
            val settings by appContainer.settingsDataStore.settingsFlow
                .collectAsStateWithLifecycle(initialValue = UserSettings())

            SnapReceiptTheme(
                darkTheme = settings.themeMode == ThemeMode.DARK,
                useSystemTheme = settings.themeMode == ThemeMode.SYSTEM
            ) {
                SnapReceiptNavGraph(container = appContainer)
            }
        }

        if (!BuildConfig.DEBUG) {
            lifecycleScope.launch(Dispatchers.IO) {
                installReleaseAppCheckProvider(applicationContext)
            }
        }
    }
}
