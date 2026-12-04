package io.github.joroizin.callrecorder

import android.app.Application
import android.content.Context
import io.github.joroizin.callrecorder.data.CallRecordingsScanner
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.RecordingStore
import io.github.joroizin.callrecorder.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var store: RecordingStore
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    override fun onCreate() {
        super.onCreate()
        DiagLog.init(this)
        settings = SettingsStore(this)
        store = RecordingStore(this)
    }

    fun syncRecordingsAsync() {
        if (_scanning.value) return
        scope.launch {
            _scanning.value = true
            try {
                val discovered = CallRecordingsScanner.scan(this@App, settings.flow.value)
                val newIds = store.syncDiscovered(discovered)
                DiagLog.log("sync: found ${discovered.size} recording(s), ${newIds.size} new")
            } catch (e: Exception) {
                DiagLog.log("sync error: ${e.message}")
            } finally {
                _scanning.value = false
            }
        }
    }
}

val Context.app: App get() = applicationContext as App
