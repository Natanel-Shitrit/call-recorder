package io.github.joroizin.callrecorder.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityEvent
import io.github.joroizin.callrecorder.app
import io.github.joroizin.callrecorder.audio.CallRecorder
import io.github.joroizin.callrecorder.data.CallKind
import io.github.joroizin.callrecorder.data.DiagLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class ActiveRecording(val kind: CallKind, val startedAt: Long)

/**
 * The recorder. It is an accessibility service for one reason only: while a call is active,
 * Android silences microphone capture for every normal app, but exempts an enabled accessibility
 * service that is in a foreground(-service) process state and captures with VOICE_RECOGNITION.
 *
 * The service handles no accessibility events. It watches the telephony call state and the audio
 * mode, and records for as long as a call is active.
 */
class RecorderAccessibilityService : AccessibilityService() {

    private class Session(
        val id: Long,
        val kind: CallKind,
        /** Best guess of when the call was created, used to find it in the call log. */
        val anchor: Long,
        val recorder: CallRecorder,
        val savedCallVolume: Int?,
    )

    private val main = Handler(Looper.getMainLooper())
    private var io: ExecutorService = Executors.newSingleThreadExecutor()
    private var scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    private lateinit var audioManager: AudioManager
    private lateinit var telephony: TelephonyManager
    private var telephonyCallback: CallStateCallback? = null
    private var modeListenerRegistered = false

    private var callState = TelephonyManager.CALL_STATE_IDLE
    private var ringStartedAt = 0L
    private var session: Session? = null
    private var pendingKind: CallKind? = null

    /** Recordings that ended while their call was still going; labelled once it is over. */
    private class AwaitingCallEnd(val id: Long, val anchor: Long)

    private val awaitingCallEnd = ArrayList<AwaitingCallEnd>()

    /** Set when the user stops a recording by hand; cleared once the call is over. */
    private var suppressedForThisCall = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var purgeTask: ScheduledFuture<*>? = null

    private val modeListener = AudioManager.OnModeChangedListener { mode ->
        DiagLog.log("audio mode -> ${modeName(mode)}")
        evaluate()
    }

    private inner class CallStateCallback : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            DiagLog.log("call state -> ${callStateName(state)}")
            if (state == TelephonyManager.CALL_STATE_RINGING && callState == TelephonyManager.CALL_STATE_IDLE) {
                ringStartedAt = System.currentTimeMillis()
            }
            callState = state
            evaluate()
            if (state == TelephonyManager.CALL_STATE_IDLE) ringStartedAt = 0L
        }
    }

    private val startRunnable = Runnable {
        val kind = pendingKind ?: return@Runnable
        pendingKind = null
        if (session == null && wantedKind() == kind) startSession(kind)
    }

    private val stopRunnable = Runnable {
        if (!callActive()) stopSession("call ended")
    }

    // ---- lifecycle -------------------------------------------------------------------------

    override fun onServiceConnected() {
        super.onServiceConnected()
        audioManager = getSystemService(AudioManager::class.java)
        telephony = getSystemService(TelephonyManager::class.java)
        // A service instance can be unbound and bound again; shutDown() retires the executors.
        if (io.isShutdown) io = Executors.newSingleThreadExecutor()
        if (scheduler.isShutdown) scheduler = Executors.newSingleThreadScheduledExecutor()
        instance = this
        _connected.value = true
        DiagLog.log("accessibility service connected")
        // This process stays alive for as long as the service is enabled, so it is the natural
        // place to enforce retention even when no call comes in and the app is never opened.
        purgeTask?.cancel(false)
        purgeTask = scheduler.scheduleWithFixedDelay(
            { purgeExpired() }, PURGE_INTERVAL_HOURS, PURGE_INTERVAL_HOURS, TimeUnit.HOURS
        )
        refreshCallbacks()
        evaluate()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopByUser()
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        if (instance !== this) return
        DiagLog.log("accessibility service disconnected")
        instance = null
        _connected.value = false
        main.removeCallbacksAndMessages(null)
        if (modeListenerRegistered) {
            audioManager.removeOnModeChangedListener(modeListener)
            modeListenerRegistered = false
        }
        telephonyCallback?.let { telephony.unregisterTelephonyCallback(it) }
        telephonyCallback = null
        stopSession("service disabled")
        io.shutdown()
        try {
            io.awaitTermination(5, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        }
        scheduler.shutdownNow()
    }

    /** (Re-)registers the listeners; called again from the UI after permissions were granted. */
    fun refreshCallbacks() {
        if (!modeListenerRegistered) {
            audioManager.addOnModeChangedListener(mainExecutor, modeListener)
            modeListenerRegistered = true
        }
        if (telephonyCallback == null &&
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                val callback = CallStateCallback()
                telephony.registerTelephonyCallback(mainExecutor, callback)
                telephonyCallback = callback
                DiagLog.log("telephony callback registered")
            } catch (e: Exception) {
                DiagLog.log("telephony callback unavailable: $e")
            }
        }
    }

    // ---- call tracking ---------------------------------------------------------------------

    /**
     * The telephony call state is authoritative when we are allowed to observe it. Without the
     * phone permission we fall back to the audio mode, which lags a little behind the call.
     */
    private fun phoneCallActive(): Boolean =
        if (telephonyCallback != null) callState == TelephonyManager.CALL_STATE_OFFHOOK
        else audioManager.mode == AudioManager.MODE_IN_CALL

    private fun voipCallActive(): Boolean =
        !phoneCallActive() && audioManager.mode == AudioManager.MODE_IN_COMMUNICATION

    private fun callActive(): Boolean = phoneCallActive() || voipCallActive()

    private fun wantedKind(): CallKind? {
        val settings = app.settings.flow.value
        return when {
            phoneCallActive() -> CallKind.PHONE.takeIf { settings.recordPhoneCalls }
            voipCallActive() -> CallKind.VOIP.takeIf { settings.recordVoipCalls }
            else -> null
        }
    }

    /** Decides, after every state change, whether a recording should start or stop. */
    private fun evaluate() {
        val active = callActive()
        if (!active) suppressedForThisCall = false
        if (!phoneCallActive() && awaitingCallEnd.isNotEmpty()) {
            val now = System.currentTimeMillis()
            awaitingCallEnd.forEach { resolveCallInfo(it.id, it.anchor, now, attempt = 0) }
            awaitingCallEnd.clear()
        }
        main.removeCallbacks(startRunnable)
        main.removeCallbacks(stopRunnable)
        pendingKind = null
        if (session == null) {
            val kind = wantedKind()
            if (kind != null && !suppressedForThisCall) {
                pendingKind = kind
                // Internet calls are detected through the audio mode alone, which some apps flip
                // briefly for other reasons, so wait a little longer before trusting it.
                main.postDelayed(startRunnable, if (kind == CallKind.PHONE) 200L else 1000L)
            }
        } else if (!active) {
            main.postDelayed(stopRunnable, 700L)
        }
    }

    fun stopByUser() {
        DiagLog.log("stop requested by user")
        suppressedForThisCall = callActive()
        main.removeCallbacks(startRunnable)
        pendingKind = null
        stopSession("stopped by user")
    }

    // ---- recording -------------------------------------------------------------------------

    private fun startSession(kind: CallKind) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            DiagLog.log("cannot record: RECORD_AUDIO not granted")
            suppressedForThisCall = true
            Notifications.alert(this, "Call not recorded", "Microphone permission is missing. Open Call Recorder to grant it.")
            return
        }
        val now = System.currentTimeMillis()
        val settings = app.settings.flow.value
        DiagLog.log("starting $kind recording (mode=${modeName(audioManager.mode)}, state=${callStateName(callState)})")

        enterForeground(kind, now)
        acquireWakeLock()

        val (id, file) = app.store.begin(now, kind)
        val recorder = CallRecorder(this, file, settings.boost, settings.bitrateKbps * 1000)
        if (!recorder.start()) {
            app.store.delete(id)
            leaveForeground()
            releaseWakeLock()
            suppressedForThisCall = true
            Notifications.alert(this, "Call not recorded", "The microphone could not be opened.")
            return
        }

        val savedVolume = if (kind == CallKind.PHONE && settings.maximizeCallVolume) maximizeCallVolume() else null
        val anchor = if (kind == CallKind.PHONE && ringStartedAt > 0) ringStartedAt else now
        session = Session(id, kind, anchor, recorder, savedVolume)
        _active.value = ActiveRecording(kind, now)
    }

    private fun stopSession(reason: String) {
        val s = session ?: return
        session = null
        _active.value = null
        s.savedCallVolume?.let { restoreCallVolume(it) }
        val endedAt = System.currentTimeMillis()
        io.execute {
            val result = s.recorder.stop()
            DiagLog.log(
                "recording finished ($reason): ${result.durationMs} ms, input ${"%.1f".format(result.inputLevelDb)} dBFS, " +
                    "silenced ${result.silencedPercent}%, error=${result.error}"
            )
            if (result.durationMs < MIN_DURATION_MS) {
                app.store.delete(s.id)
            } else {
                app.store.finish(s.id, result.durationMs, result.silencedPercent)
                if (result.silencedPercent >= 50) {
                    Notifications.alert(
                        this,
                        "Recording is silent",
                        "Android blocked the microphone during this call. Check that the Call Recorder accessibility service is still enabled.",
                    )
                }
            }
            val saved = result.durationMs >= MIN_DURATION_MS
            purgeExpired()
            main.post {
                if (saved && s.kind == CallKind.PHONE) {
                    // The call log entry only exists once the call itself has ended.
                    if (phoneCallActive()) awaitingCallEnd += AwaitingCallEnd(s.id, s.anchor)
                    else resolveCallInfo(s.id, s.anchor, endedAt, attempt = 0)
                }
                if (session == null) {
                    leaveForeground()
                    releaseWakeLock()
                }
            }
        }
    }

    private fun purgeExpired() {
        try {
            app.purgeExpired()
        } catch (e: Exception) {
            DiagLog.log("retention purge failed: $e")
        }
    }

    /** The call log entry is written a moment after the call ends, so retry a few times. */
    private fun resolveCallInfo(id: Long, anchor: Long, endedAt: Long, attempt: Int) {
        if (attempt >= CALL_LOG_DELAYS_MS.size || scheduler.isShutdown) return
        scheduler.schedule({
            val info = try {
                CallInfoResolver.lookup(this, anchor, endedAt)
            } catch (e: Exception) {
                DiagLog.log("call log lookup failed: $e")
                null
            }
            if (info != null) {
                app.store.setCallInfo(id, info.direction, info.number, info.name)
                DiagLog.log("call details attached (attempt ${attempt + 1})")
            } else {
                resolveCallInfo(id, anchor, endedAt, attempt + 1)
            }
        }, CALL_LOG_DELAYS_MS[attempt], TimeUnit.MILLISECONDS)
    }

    /**
     * A foreground service keeps this process in a state the audio policy counts as "on top"
     * even when the screen turns off mid-call. The accessibility binding alone only guarantees
     * that while the device is awake, so a failure here is logged but not fatal.
     */
    private fun enterForeground(kind: CallKind, startedAt: Long) {
        try {
            startForeground(
                Notifications.ID_RECORDING,
                Notifications.recording(this, kind, startedAt),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } catch (e: Exception) {
            DiagLog.log("startForeground failed: $e")
        }
    }

    private fun leaveForeground() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            DiagLog.log("stopForeground failed: $e")
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "callrecorder:recording")
                .apply { setReferenceCounted(false) }
        }
        wakeLock?.acquire(MAX_CALL_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    /** A louder earpiece leaks more of the other party into the microphone. */
    private fun maximizeCallVolume(): Int? = try {
        val stream = AudioManager.STREAM_VOICE_CALL
        val saved = audioManager.getStreamVolume(stream)
        audioManager.setStreamVolume(stream, audioManager.getStreamMaxVolume(stream), 0)
        saved
    } catch (e: Exception) {
        DiagLog.log("could not raise call volume: $e")
        null
    }

    private fun restoreCallVolume(volume: Int) {
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_VOICE_CALL, volume, 0)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ACTION_STOP = "io.github.joroizin.callrecorder.action.STOP"
        private const val MIN_DURATION_MS = 1_000L
        private const val MAX_CALL_MS = 6 * 60 * 60 * 1000L
        private const val PURGE_INTERVAL_HOURS = 6L
        private val CALL_LOG_DELAYS_MS = longArrayOf(1_500, 3_000, 6_000, 12_000)

        @Volatile
        var instance: RecorderAccessibilityService? = null
            private set

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected

        private val _active = MutableStateFlow<ActiveRecording?>(null)
        val active: StateFlow<ActiveRecording?> = _active

        private fun modeName(mode: Int) = when (mode) {
            AudioManager.MODE_NORMAL -> "NORMAL"
            AudioManager.MODE_RINGTONE -> "RINGTONE"
            AudioManager.MODE_IN_CALL -> "IN_CALL"
            AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
            AudioManager.MODE_CALL_SCREENING -> "CALL_SCREENING"
            else -> "mode $mode"
        }

        private fun callStateName(state: Int) = when (state) {
            TelephonyManager.CALL_STATE_IDLE -> "IDLE"
            TelephonyManager.CALL_STATE_RINGING -> "RINGING"
            TelephonyManager.CALL_STATE_OFFHOOK -> "OFFHOOK"
            else -> "state $state"
        }
    }
}
