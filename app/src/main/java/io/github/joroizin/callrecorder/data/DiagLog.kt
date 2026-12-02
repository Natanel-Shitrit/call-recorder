package io.github.joroizin.callrecorder.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small on-device event log (audio modes, call states, recorder results) so a failed recording
 * can be diagnosed without adb. Never contains phone numbers or contact names.
 */
object DiagLog {
    private const val TAG = "CallRec"
    private const val MAX_BYTES = 200 * 1024L

    private var file: File? = null
    private var previous: File? = null
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(context: Context) {
        file = File(context.filesDir, "diag.log")
        previous = File(context.filesDir, "diag.1.log")
    }

    @Synchronized
    fun log(message: String) {
        Log.i(TAG, message)
        val f = file ?: return
        try {
            if (f.length() > MAX_BYTES) {
                previous?.delete()
                f.renameTo(previous!!)
            }
            f.appendText("${stamp.format(Date())}  $message\n")
        } catch (_: IOException) {
        }
    }

    @Synchronized
    fun read(maxLines: Int = 400): String {
        val lines = ArrayList<String>()
        for (f in listOfNotNull(previous, file)) {
            try {
                if (f.exists()) lines += f.readLines()
            } catch (_: IOException) {
            }
        }
        return lines.takeLast(maxLines).joinToString("\n")
    }

    @Synchronized
    fun clear() {
        file?.delete()
        previous?.delete()
    }
}
