package io.github.joroizin.callrecorder

import android.app.Application
import android.content.Context
import io.github.joroizin.callrecorder.ai.CallProcessingCoordinator
import io.github.joroizin.callrecorder.ai.ModelManager
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.RecordingStore
import io.github.joroizin.callrecorder.data.SettingsStore

class App : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var store: RecordingStore
        private set
    lateinit var models: ModelManager
        private set
    lateinit var coordinator: CallProcessingCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        DiagLog.init(this)
        settings = SettingsStore(this)
        store = RecordingStore(this)
        models = ModelManager(this)
        coordinator = CallProcessingCoordinator(this, store, settings)
    }
}

val Context.app: App get() = applicationContext as App
