package io.github.joroizin.callrecorder.service

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.shell.IShellCapture
import io.github.joroizin.callrecorder.shell.ShellCaptureService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

/**
 * Everything the app knows about Shizuku, the optional helper behind "high quality recording".
 *
 * Shizuku is a separate app the user installs and starts through Android's wireless debugging.
 * Once running, it can start code of an app the user approved as the ADB shell user. This app
 * uses that for exactly one class, [ShellCaptureService].
 */
object ShizukuAccess {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    enum class State {
        /** The Shizuku app is not on this phone. */
        NOT_INSTALLED,

        /** Installed, but its service is not running (it stops on every reboot). */
        NOT_RUNNING,

        /** Running, but the user has not allowed this app to use it. */
        NOT_ALLOWED,

        READY,
    }

    private val _changes = MutableStateFlow(0)

    /** Ticks whenever [state] may have changed, so the UI knows to read it again. */
    val changes: StateFlow<Int> = _changes

    private const val PERMISSION_REQUEST = 1

    /** Registers the listeners once per process. They are all called on the main thread. */
    fun init() {
        Shizuku.addBinderReceivedListenerSticky { _changes.value++ }
        Shizuku.addBinderDeadListener { _changes.value++ }
        Shizuku.addRequestPermissionResultListener { _, _ -> _changes.value++ }
    }

    fun state(context: Context): State = try {
        when {
            !Shizuku.pingBinder() -> if (installed(context)) State.NOT_RUNNING else State.NOT_INSTALLED
            // Versions before 11 used a different permission model and are long obsolete.
            Shizuku.isPreV11() -> State.NOT_RUNNING
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> State.READY
            else -> State.NOT_ALLOWED
        }
    } catch (e: Exception) {
        State.NOT_RUNNING
    }

    /** Shows Shizuku's own "allow this app?" dialog. The answer arrives through [changes]. */
    fun requestPermission(): Boolean = try {
        Shizuku.requestPermission(PERMISSION_REQUEST)
        true
    } catch (e: Exception) {
        DiagLog.log("shizuku: permission request failed: $e")
        false
    }

    private fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/**
 * The connection to the capture process. Starting that process takes a moment, so it is started
 * as early as a call is known about and shut down again when the call is over: outside of calls
 * nothing of this app runs with elevated privileges.
 *
 * Main thread only.
 */
class ShellLink(context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val args = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShellCaptureService::class.java.name)
    )
        .daemon(false) // dies with the app
        .processNameSuffix("capture")
        .tag("capture")
        .debuggable(false)
        .version(versionCode(context))

    private var bound = false
    private var service: IShellCapture? = null
    private val waiters = ArrayList<Waiter>()

    private inner class Waiter(val callback: (IShellCapture?) -> Unit) : Runnable {
        /** Timed out. */
        override fun run() {
            if (waiters.remove(this)) callback(null)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (!bound) return
            val connected = binder?.takeIf { it.pingBinder() }?.let { IShellCapture.Stub.asInterface(it) }
            service = connected
            DiagLog.log("high quality: service ${if (connected != null) "connected" else "unusable"}")
            deliver(connected)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (bound) DiagLog.log("high quality: service gone")
            service = null
            bound = false
            deliver(null)
        }
    }

    /** Starts the capture process unless it is already there. False if Shizuku is not usable. */
    fun connect(): Boolean {
        if (bound) return true
        return try {
            Shizuku.bindUserService(args, connection)
            bound = true
            true
        } catch (e: Throwable) {
            DiagLog.log("high quality: could not start the service: $e")
            false
        }
    }

    /** Calls back with the service once it is up, or with null if that takes too long. */
    fun whenConnected(timeoutMs: Long, callback: (IShellCapture?) -> Unit) {
        val current = service
        if (current != null) {
            callback(current)
            return
        }
        val waiter = Waiter(callback)
        waiters += waiter
        handler.postDelayed(waiter, timeoutMs)
    }

    /** Ends the capture process. */
    fun disconnect() {
        deliver(null)
        if (!bound) return
        bound = false
        service = null
        try {
            Shizuku.unbindUserService(args, connection, true)
        } catch (e: Throwable) {
            DiagLog.log("high quality: could not stop the service: $e")
        }
    }

    private fun deliver(result: IShellCapture?) {
        if (waiters.isEmpty()) return
        val pending = ArrayList(waiters)
        waiters.clear()
        pending.forEach {
            handler.removeCallbacks(it)
            it.callback(result)
        }
    }

    private companion object {
        /** A new app version must not be served by a capture process left over from the old one. */
        fun versionCode(context: Context): Int = try {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        } catch (_: Exception) {
            1
        }
    }
}
