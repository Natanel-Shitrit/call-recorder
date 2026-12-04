package io.github.joroizin.callrecorder.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import io.github.joroizin.callrecorder.data.Direction
import kotlin.math.abs

data class CallInfo(val direction: Direction, val number: String?, val name: String?)

/**
 * Enriches native GrapheneOS call recordings by matching timestamps against the system call log
 * and resolving phone numbers to contact display names. All permissions are optional.
 */
object CallInfoResolver {

    fun lookup(context: Context, anchor: Long, endedAt: Long): CallInfo? {
        if (!granted(context, Manifest.permission.READ_CALL_LOG)) return null
        val from = anchor - WINDOW_BEFORE_MS
        val to = endedAt + WINDOW_AFTER_MS
        var best: CallInfo? = null
        var bestDistance = Long.MAX_VALUE
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE),
                "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} <= ? AND ${CallLog.Calls.TYPE} IN (?, ?)",
                arrayOf(
                    from.toString(),
                    to.toString(),
                    CallLog.Calls.INCOMING_TYPE.toString(),
                    CallLog.Calls.OUTGOING_TYPE.toString(),
                ),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val distance = abs(c.getLong(3) - anchor)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        val number = c.getString(0)?.takeIf { it.isNotBlank() }
                        val direction =
                            if (c.getInt(1) == CallLog.Calls.INCOMING_TYPE) Direction.INCOMING else Direction.OUTGOING
                        best = CallInfo(direction, number, c.getString(2)?.takeIf { it.isNotBlank() })
                    }
                }
            }
        } catch (_: SecurityException) {
            return null
        }
        val found = best ?: return null
        if (found.name == null && found.number != null) {
            return found.copy(name = contactName(context, found.number))
        }
        return found
    }

    fun contactName(context: Context, number: String): String? {
        if (!granted(context, Manifest.permission.READ_CONTACTS)) return null
        return try {
            context.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** An incoming call's log entry is dated when it started ringing, not when recording started. */
    private const val WINDOW_BEFORE_MS = 120_000L
    private const val WINDOW_AFTER_MS = 15_000L
}
