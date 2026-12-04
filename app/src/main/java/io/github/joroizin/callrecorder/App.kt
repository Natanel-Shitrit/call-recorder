package io.github.joroizin.callrecorder

import android.app.Application
import android.content.Context
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.RecordingStore
import io.github.joroizin.callrecorder.data.SettingsStore

class App : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var store: RecordingStore
        private set

    override fun onCreate() {
        super.onCreate()
        DiagLog.init(this)
        settings = SettingsStore(this)
        store = RecordingStore(this)
    }
}

val Context.app: App get() = applicationContext as App
