package io.github.joroizin.callrecorder.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.joroizin.callrecorder.app

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme { AppRoot() }
        }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = colors, content = content)
}

private enum class Screen { RECORDINGS, SETTINGS, DIAGNOSTICS }

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.RECORDINGS) }
    var status by remember { mutableStateOf(readSetupStatus(context)) }
    val refresh = { status = readSetupStatus(context) }

    // Re-check permissions and scan GrapheneOS Recordings/CallRecordings whenever returning to the app.
    LifecycleResumeEffect(Unit) {
        refresh()
        if (readSetupStatus(context).hasRecordingsAccess) {
            context.app.coordinator.syncRecordingsAsync()
        }
        onPauseOrDispose { }
    }

    when (screen) {
        Screen.RECORDINGS -> RecordingsScreen(
            status = status,
            onStatusChanged = {
                refresh()
                if (readSetupStatus(context).hasRecordingsAccess) {
                    context.app.coordinator.syncRecordingsAsync()
                }
            },
            onOpenSettings = { screen = Screen.SETTINGS },
        )

        Screen.SETTINGS -> {
            BackHandler { screen = Screen.RECORDINGS }
            SettingsScreen(
                status = status,
                onStatusChanged = {
                    refresh()
                    if (readSetupStatus(context).hasRecordingsAccess) {
                        context.app.coordinator.syncRecordingsAsync()
                    }
                },
                onBack = { screen = Screen.RECORDINGS },
                onOpenDiagnostics = { screen = Screen.DIAGNOSTICS },
            )
        }

        Screen.DIAGNOSTICS -> {
            BackHandler { screen = Screen.SETTINGS }
            DiagnosticsScreen(onBack = { screen = Screen.SETTINGS })
        }
    }
}
