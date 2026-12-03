package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.notifications.NivaNotificationHelper
import com.example.ui.AppContent
import com.example.ui.theme.NivaBgDeep
import com.example.ui.theme.NivaTheme

class MainActivity : ComponentActivity() {
    private var pendingLaunchAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingLaunchAction = intent?.getStringExtra(NivaNotificationHelper.EXTRA_LAUNCH_ACTION)

        // STEP 1: Enable dark cosmic edge-to-edge rendering
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(NivaBgDeep.toArgb())
        )

        // STEP 2: Render Compose UI
        setContent {
            NivaTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppContent(
                        launchAction = pendingLaunchAction,
                        onLaunchActionConsumed = { pendingLaunchAction = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val action = intent.getStringExtra(NivaNotificationHelper.EXTRA_LAUNCH_ACTION)
        if (!action.isNullOrBlank()) {
            pendingLaunchAction = action
        }
    }
}
