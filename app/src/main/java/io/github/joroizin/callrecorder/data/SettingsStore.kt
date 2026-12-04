package io.github.joroizin.callrecorder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    /** The user chose "Not now" for the optional setup items on the home screen. */
    val hideSetupHints: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            hideSetupHints = prefs.getBoolean("hideSetupHints", d.hideSetupHints),
        )
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val v = transform(_flow.value)
        prefs.edit()
            .putBoolean("hideSetupHints", v.hideSetupHints)
            .apply()
        _flow.value = v
    }
}
