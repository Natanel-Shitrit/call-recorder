package io.github.joroizin.callrecorder.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class TranscriptionLanguage(val code: String, val label: String) {
    AUTO("auto", "Auto-detect"),
    ENGLISH("en", "English"),
    HEBREW("he", "Hebrew"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    ARABIC("ar", "Arabic"),
    RUSSIAN("ru", "Russian"),
}

data class AppSettings(
    /** Persisted SAF tree URI for the GrapheneOS Recordings/CallRecordings directory. */
    val folderTreeUri: String? = null,
    val folderDisplayName: String? = null,
    /** Also scan MediaStore audio under Recordings/CallRecordings when permission is granted. */
    val useMediaStoreScan: Boolean = true,
    /** On-device Whisper GGML/GGUF model file path inside app storage. */
    val whisperModelPath: String? = null,
    val whisperModelName: String? = null,
    /** On-device GGUF LLM model file path for summarization & query expansion. */
    val llmModelPath: String? = null,
    val llmModelName: String? = null,
    /** Optional on-device GGUF embedding model file path for semantic vector search. */
    val embedModelPath: String? = null,
    val embedModelName: String? = null,
    val transcriptionLanguage: TranscriptionLanguage = TranscriptionLanguage.AUTO,
    val autoProcessNewCalls: Boolean = false,
    val hideSetupHints: Boolean = false,
) {
    val hasWhisperModel: Boolean get() = !whisperModelPath.isNullOrBlank()
    val hasLlmModel: Boolean get() = !llmModelPath.isNullOrBlank()
    val hasEmbedModel: Boolean get() = !embedModelPath.isNullOrBlank()
}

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
            whisperModelPath = prefs.getString("whisperModelPath", d.whisperModelPath),
            whisperModelName = prefs.getString("whisperModelName", d.whisperModelName),
            llmModelPath = prefs.getString("llmModelPath", d.llmModelPath),
            llmModelName = prefs.getString("llmModelName", d.llmModelName),
            embedModelPath = prefs.getString("embedModelPath", d.embedModelPath),
            embedModelName = prefs.getString("embedModelName", d.embedModelName),
            transcriptionLanguage = TranscriptionLanguage.entries
                .firstOrNull { it.name == prefs.getString("transcriptionLanguage", null) }
                ?: d.transcriptionLanguage,
            autoProcessNewCalls = prefs.getBoolean("autoProcessNewCalls", d.autoProcessNewCalls),
            hideSetupHints = prefs.getBoolean("hideSetupHints", d.hideSetupHints),
        )
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val v = transform(_flow.value)
        prefs.edit()
            .putString("folderTreeUri", v.folderTreeUri)
            .putString("folderDisplayName", v.folderDisplayName)
            .putBoolean("useMediaStoreScan", v.useMediaStoreScan)
            .putString("whisperModelPath", v.whisperModelPath)
            .putString("whisperModelName", v.whisperModelName)
            .putString("llmModelPath", v.llmModelPath)
            .putString("llmModelName", v.llmModelName)
            .putString("embedModelPath", v.embedModelPath)
            .putString("embedModelName", v.embedModelName)
            .putString("transcriptionLanguage", v.transcriptionLanguage.name)
            .putBoolean("autoProcessNewCalls", v.autoProcessNewCalls)
            .putBoolean("hideSetupHints", v.hideSetupHints)
            .apply()
        _flow.value = v
    }
}
