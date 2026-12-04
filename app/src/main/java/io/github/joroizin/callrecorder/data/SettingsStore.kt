package io.github.joroizin.callrecorder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    /** Persisted SAF tree URI for the GrapheneOS Recordings/CallRecordings directory. */
    val folderTreeUri: String? = null,
    val folderDisplayName: String? = null,
    /** Also scan MediaStore audio under Recordings/CallRecordings when permission is granted. */
    val useMediaStoreScan: Boolean = true,
    /** The user chose "Not now" for the optional setup items on the home screen. */
    val hideSetupHints: Boolean = false,
    /** Use wallpaper Material You dynamic colors instead of Recall's default teal theme. */
    val useDynamicColor: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            folderTreeUri = prefs.getString("folderTreeUri", d.folderTreeUri),
            folderDisplayName = prefs.getString("folderDisplayName", d.folderDisplayName),
            useMediaStoreScan = prefs.getBoolean("useMediaStoreScan", d.useMediaStoreScan),
            hideSetupHints = prefs.getBoolean("hideSetupHints", d.hideSetupHints),
            useDynamicColor = prefs.getBoolean("useDynamicColor", d.useDynamicColor),
        )
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val v = transform(_flow.value)
        prefs.edit()
            .putString("folderTreeUri", v.folderTreeUri)
            .putString("folderDisplayName", v.folderDisplayName)
            .putBoolean("useMediaStoreScan", v.useMediaStoreScan)
            .putBoolean("hideSetupHints", v.hideSetupHints)
            .putBoolean("useDynamicColor", v.useDynamicColor)
            .apply()
        _flow.value = v
    }
}
