package io.github.joroizin.callrecorder.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joroizin.callrecorder.app

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppRoot()
        }
    }
}

private enum class Screen { RECORDINGS, SETTINGS, DIAGNOSTICS }

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val styleStore = remember(context) { UiStyleStore(context) }
    val styleConfig by styleStore.flow.collectAsStateWithLifecycle()
    val settings by context.app.settings.flow.collectAsStateWithLifecycle()

    var screen by rememberSaveable { mutableStateOf(Screen.RECORDINGS) }
    var showStylePicker by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf(readSetupStatus(context)) }
    val refresh = { status = readSetupStatus(context) }

    LifecycleResumeEffect(Unit) {
        val current = readSetupStatus(context)
        if (current != status) status = current
        if (current.hasRecordingsAccess) {
            context.app.syncRecordingsAsync(force = false)
        }
        onPauseOrDispose { }
    }

    RecallTheme(
        themeOption = styleConfig.themeOption,
        appearanceOverride = styleConfig.appearanceOverride,
        useDynamicColorSetting = settings.useDynamicColor,
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val slideOffset: (Int) -> Int = { fullWidth -> if (forward) fullWidth / 5 else -fullWidth / 5 }
                val exitOffset: (Int) -> Int = { fullWidth -> if (forward) -fullWidth / 6 else fullWidth / 6 }
                (fadeIn(tween(220)) + slideInHorizontally(tween(240), initialOffsetX = slideOffset)) togetherWith
                    (fadeOut(tween(160)) + slideOutHorizontally(tween(220), targetOffsetX = exitOffset))
            },
            label = "screen-nav",
        ) { activeScreen ->
            when (activeScreen) {
                Screen.RECORDINGS -> RecordingsScreen(
                    status = status,
                    styleConfig = styleConfig,
                    onStatusChanged = {
                        refresh()
                        if (readSetupStatus(context).hasRecordingsAccess) {
                            context.app.syncRecordingsAsync()
                        }
                    },
                    onOpenSettings = { screen = Screen.SETTINGS },
                    onOpenStylePicker = { showStylePicker = true },
                )

                Screen.SETTINGS -> {
                    BackHandler { screen = Screen.RECORDINGS }
                    SettingsScreen(
                        status = status,
                        styleConfig = styleConfig,
                        onStatusChanged = {
                            refresh()
                            if (readSetupStatus(context).hasRecordingsAccess) {
                                context.app.syncRecordingsAsync()
                            }
                        },
                        onBack = { screen = Screen.RECORDINGS },
                        onOpenDiagnostics = { screen = Screen.DIAGNOSTICS },
                        onOpenStylePicker = { showStylePicker = true },
                    )
                }

                Screen.DIAGNOSTICS -> {
                    BackHandler { screen = Screen.SETTINGS }
                    DiagnosticsScreen(
                        styleConfig = styleConfig,
                        onBack = { screen = Screen.SETTINGS },
                        onOpenStylePicker = { showStylePicker = true },
                    )
                }
            }
        }

        if (showStylePicker) {
            UiStylePickerSheet(
                config = styleConfig,
                onUpdate = { transform -> styleStore.update(transform) },
                onReset = { styleStore.resetToRecommended() },
                onDismiss = { showStylePicker = false },
            )
        }
    }
}
