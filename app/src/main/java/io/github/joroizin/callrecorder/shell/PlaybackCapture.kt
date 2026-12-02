package io.github.joroizin.callrecorder.shell

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.util.Log
import java.lang.reflect.InvocationTargetException

/**
 * Captures the other party of an internet call.
 *
 * WhatsApp, Signal and the like do not use the phone's telephony audio, so there is no "downlink"
 * to read. What they do is play the other person's voice like any app plays sound, labelled as
 * voice communication. Android can route a copy of everything with that label into a recorder
 * while it keeps playing normally. This is the mechanism behind screen recording with sound, but
 * registered directly, which the shell user is allowed to do and which also covers apps that
 * opted out of being screen-recorded.
 *
 * The classes involved (android.media.audiopolicy) are system APIs that are not part of the
 * public SDK, hence the reflection. They are free to use in this process, which is not an app.
 * Android caps this kind of capture at 16 kHz mono.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
internal class PlaybackCapture private constructor(val record: AudioRecord, private val policy: Any) {

    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Stops routing call audio to us. The recorder itself is released by the caller. */
    fun close() {
        if (closed.compareAndSet(false, true)) unregister(policy)
    }

    companion object {
        private const val TAG = "CallRecShell"
        private const val PACKAGE = "android.media.audiopolicy."

        fun open(context: Context, sampleRate: Int): PlaybackCapture = unwrapped {
            val ruleClass = Class.forName(PACKAGE + "AudioMixingRule")
            val ruleBuilderClass = Class.forName(PACKAGE + "AudioMixingRule\$Builder")
            val mixClass = Class.forName(PACKAGE + "AudioMix")
            val mixBuilderClass = Class.forName(PACKAGE + "AudioMix\$Builder")
            val policyClass = Class.forName(PACKAGE + "AudioPolicy")
            val policyBuilderClass = Class.forName(PACKAGE + "AudioPolicy\$Builder")
            val int = Int::class.javaPrimitiveType
            val boolean = Boolean::class.javaPrimitiveType

            // Which sound: everything apps play as voice communication, and nothing else.
            val ruleBuilder = ruleBuilderClass.getConstructor().newInstance()
            ruleBuilderClass.getMethod("setTargetMixRole", int)
                .invoke(ruleBuilder, ruleClass.getField("MIX_ROLE_PLAYERS").getInt(null))
            ruleBuilderClass.getMethod("addMixRule", int, Any::class.java).invoke(
                ruleBuilder,
                ruleClass.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build(),
            )
            ruleBuilderClass.getMethod("voiceCommunicationCaptureAllowed", boolean).invoke(ruleBuilder, true)
            ruleBuilderClass.getMethod("allowPrivilegedPlaybackCapture", boolean).invoke(ruleBuilder, true)
            val rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder)

            // Where it goes: a copy to us, while the original still reaches the earpiece.
            val mixBuilder = mixBuilderClass.getConstructor(ruleClass).newInstance(rule)
            mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(
                mixBuilder,
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            mixBuilderClass.getMethod("setRouteFlags", int)
                .invoke(mixBuilder, mixClass.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null))
            val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)

            val policyBuilder = policyBuilderClass.getConstructor(Context::class.java).newInstance(context)
            policyBuilderClass.getMethod("addMix", mixClass).invoke(policyBuilder, mix)
            val policy = policyBuilderClass.getMethod("build").invoke(policyBuilder)!!

            val status = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", policyClass)
                .apply { isAccessible = true }
                .invoke(null, policy) as Int
            check(status == 0) { "the audio policy was refused ($status)" }
            try {
                adoptIdentity(context)
                val record = policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix) as? AudioRecord
                    ?: error("no recorder for the audio policy")
                try {
                    check(record.state == AudioRecord.STATE_INITIALIZED) { "playback recorder not initialized" }
                    record.startRecording()
                    check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "playback recorder did not start" }
                } catch (e: Exception) {
                    runCatching { record.release() }
                    throw e
                }
                PlaybackCapture(record, policy)
            } catch (e: Throwable) {
                unregister(policy)
                throw e
            }
        }

        /**
         * The policy creates its recorder itself and attributes it to the process's default
         * application. In this process that is a placeholder named "android", a package that
         * does not belong to the shell user, and Android refuses the recorder for that mismatch.
         * Putting [context] behind the default application makes the two agree. (The telephony
         * recorders do not need this: they are handed the context directly.)
         */
        private fun adoptIdentity(context: Context) {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val activityThread = activityThreadClass.getMethod("currentActivityThread").invoke(null)
                ?: error("no ActivityThread in the capture process")
            val application = Application()
            ContextWrapper::class.java.getDeclaredField("mBase").apply { isAccessible = true }.set(application, context)
            activityThreadClass.getDeclaredField("mInitialApplication").apply { isAccessible = true }
                .set(activityThread, application)
        }

        private fun unregister(policy: Any) {
            try {
                AudioManager::class.java
                    .getDeclaredMethod("unregisterAudioPolicyAsyncStatic", Class.forName(PACKAGE + "AudioPolicy"))
                    .apply { isAccessible = true }
                    .invoke(null, policy)
            } catch (e: Throwable) {
                Log.w(TAG, "could not unregister the audio policy", e)
            }
        }

        /** Reflection wraps whatever the called method threw; report the real cause. */
        private inline fun <T> unwrapped(block: () -> T): T = try {
            block()
        } catch (e: InvocationTargetException) {
            throw e.cause ?: e
        }
    }
}
