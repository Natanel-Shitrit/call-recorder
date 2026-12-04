package io.github.joroizin.callrecorder.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Direction { INCOMING, OUTGOING, UNKNOWN }

data class DiscoveredAudioFile(
    val uri: String,
    val fileName: String,
    val mimeType: String,
    val startedAt: Long,
    val durationMs: Long,
    val direction: Direction,
    val number: String?,
    val name: String?,
    val sizeBytes: Long,
    val lastModified: Long,
)

@Immutable
data class Recording(
    val id: Long,
    val uri: String,
    val fileName: String,
    val mimeType: String,
    val startedAt: Long,
    val durationMs: Long,
    val direction: Direction,
    val number: String?,
    val name: String?,
    val sizeBytes: Long,
    val lastModified: Long,
    val starred: Boolean = false,
) {
    val contentUri: Uri get() = Uri.parse(uri)

    val title: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: number?.takeIf { it.isNotBlank() }
            ?: fileName.substringBeforeLast('.')
}

/** Local SQLite index over GrapheneOS native call recordings stored in `Recordings/CallRecordings`. */
class RecordingStore(context: Context) {
    private val db = Db(context.applicationContext)
    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> = _recordings

    init {
        db.writableDatabase
        reload()
    }

    /** Returns an in-memory URI -> Recording snapshot for fast incremental scanning. */
    fun existingByUriSnapshot(): Map<String, Recording> {
        val current = _recordings.value
        val map = HashMap<String, Recording>(current.size * 2)
        for (rec in current) {
            map[rec.uri] = rec
        }
        return map
    }

    /** Synchronizes the SQLite index with files currently discovered in `Recordings/CallRecordings`. */
    @Synchronized
    fun syncDiscovered(files: List<DiscoveredAudioFile>): List<Long> {
        val wdb = db.writableDatabase
        val existingByUri = HashMap<String, ExistingMeta>()
        wdb.rawQuery(
            "SELECT id, uri, last_modified, size_bytes, duration_ms, name, number, direction FROM $TABLE",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                existingByUri[c.getString(1)] = ExistingMeta(
                    id = c.getLong(0),
                    lastModified = c.getLong(2),
                    sizeBytes = c.getLong(3),
                    durationMs = c.getLong(4),
                    name = c.getString(5),
                    number = c.getString(6),
                    direction = runCatching { Direction.valueOf(c.getString(7)) }.getOrDefault(Direction.UNKNOWN),
                )
            }
        }

        val seenUris = HashSet<String>(files.size * 2)
        val newIds = ArrayList<Long>()
        var changed = false

        wdb.beginTransaction()
        try {
            for (file in files) {
                seenUris += file.uri
                val existing = existingByUri[file.uri]
                if (existing == null) {
                    val id = wdb.insertOrThrow(TABLE, null, ContentValues().apply {
                        put("uri", file.uri)
                        put("file_name", file.fileName)
                        put("mime_type", file.mimeType)
                        put("started_at", file.startedAt)
                        put("duration_ms", file.durationMs)
                        put("direction", file.direction.name)
                        put("number", file.number)
                        put("name", file.name)
                        put("size_bytes", file.sizeBytes)
                        put("last_modified", file.lastModified)
                    })
                    newIds += id
                    changed = true
                } else {
                    val contentChanged = existing.lastModified != file.lastModified || existing.sizeBytes != file.sizeBytes
                    val needsDurationFill = existing.durationMs <= 0L && file.durationMs > 0L
                    val needsMetadataFill = (existing.name.isNullOrBlank() && !file.name.isNullOrBlank()) ||
                        (existing.number.isNullOrBlank() && !file.number.isNullOrBlank()) ||
                        (existing.direction == Direction.UNKNOWN && file.direction != Direction.UNKNOWN)

                    if (contentChanged || needsDurationFill || needsMetadataFill) {
                        val cv = ContentValues().apply {
                            put("file_name", file.fileName)
                            put("mime_type", file.mimeType)
                            put("size_bytes", file.sizeBytes)
                            put("last_modified", file.lastModified)
                            if (file.durationMs > 0) put("duration_ms", file.durationMs)
                            if (existing.name.isNullOrBlank() && !file.name.isNullOrBlank()) put("name", file.name)
                            if (existing.number.isNullOrBlank() && !file.number.isNullOrBlank()) put("number", file.number)
                            if (existing.direction == Direction.UNKNOWN && file.direction != Direction.UNKNOWN) {
                                put("direction", file.direction.name)
                            }
                            if (contentChanged) put("started_at", file.startedAt)
                        }
                        wdb.update(TABLE, cv, "id = ?", arrayOf(existing.id.toString()))
                        changed = true
                    }
                }
            }

            for ((uri, meta) in existingByUri) {
                if (uri !in seenUris) {
                    wdb.delete(TABLE, "id = ?", arrayOf(meta.id.toString()))
                    changed = true
                }
            }

            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        if (changed) reload()
        return newIds
    }

    /** Batch-updates probed audio durations (in ms) for newly discovered files without a full DB reload. */
    @Synchronized
    fun updateDurations(durationsById: Map<Long, Long>) {
        if (durationsById.isEmpty()) return
        val wdb = db.writableDatabase
        var updatedAny = false
        wdb.beginTransaction()
        try {
            val cv = ContentValues(1)
            for ((id, durationMs) in durationsById) {
                if (durationMs <= 0L) continue
                cv.put("duration_ms", durationMs)
                wdb.update(TABLE, cv, "id = ?", arrayOf(id.toString()))
                updatedAny = true
            }
            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        if (!updatedAny) return
        val current = _recordings.value
        val patched = ArrayList<Recording>(current.size)
        for (rec in current) {
            val dur = durationsById[rec.id]
            patched += if (dur != null && dur > 0L) rec.copy(durationMs = dur) else rec
        }
        _recordings.value = patched
    }

    /** Toggles favorite/star status for [id] and updates the in-memory snapshot immediately. */
    @Synchronized
    fun setStarred(id: Long, starred: Boolean) {
        val cv = ContentValues(1).apply { put("starred", if (starred) 1 else 0) }
        db.writableDatabase.update(TABLE, cv, "id = ?", arrayOf(id.toString()))
        val current = _recordings.value
        val patched = ArrayList<Recording>(current.size)
        for (rec in current) {
            patched += if (rec.id == id) rec.copy(starred = starred) else rec
        }
        _recordings.value = patched
    }

    @Synchronized
    fun delete(id: Long) {
        db.writableDatabase.delete(TABLE, "id = ?", arrayOf(id.toString()))
        reload()
    }

    private fun reload() {
        val list = ArrayList<Recording>()
        db.readableDatabase.rawQuery(
            "SELECT id, uri, file_name, mime_type, started_at, duration_ms, direction, number, name, " +
                "size_bytes, last_modified, starred FROM $TABLE ORDER BY started_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                list += Recording(
                    id = c.getLong(0),
                    uri = c.getString(1),
                    fileName = c.getString(2),
                    mimeType = c.getString(3),
                    startedAt = c.getLong(4),
                    durationMs = c.getLong(5),
                    direction = runCatching { Direction.valueOf(c.getString(6)) }.getOrDefault(Direction.UNKNOWN),
                    number = c.getString(7),
                    name = c.getString(8),
                    sizeBytes = c.getLong(9),
                    lastModified = c.getLong(10),
                    starred = c.getInt(11) != 0,
                )
            }
        }
        _recordings.value = list
    }

    private data class ExistingMeta(
        val id: Long,
        val lastModified: Long,
        val sizeBytes: Long,
        val durationMs: Long,
        val name: String?,
        val number: String?,
        val direction: Direction,
    )

    private class Db(context: Context) : SQLiteOpenHelper(context, "call_notes.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "uri TEXT NOT NULL UNIQUE, " +
                    "file_name TEXT NOT NULL, " +
                    "mime_type TEXT NOT NULL DEFAULT 'audio/*', " +
                    "started_at INTEGER NOT NULL, " +
                    "duration_ms INTEGER NOT NULL DEFAULT 0, " +
                    "direction TEXT NOT NULL DEFAULT 'UNKNOWN', " +
                    "number TEXT, " +
                    "name TEXT, " +
                    "size_bytes INTEGER NOT NULL DEFAULT 0, " +
                    "last_modified INTEGER NOT NULL DEFAULT 0, " +
                    "starred INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_recordings_started_at ON $TABLE(started_at DESC)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_recordings_started_at ON $TABLE(started_at DESC)")
                // Clear stale placeholder names produced by earlier CallRecord_ prefix parsing.
                db.execSQL(
                    "UPDATE $TABLE SET name = NULL WHERE LOWER(TRIM(name)) IN " +
                        "('record', 'recording', 'call', 'call record', 'callrecord', 'call recording', 'callrecording', 'unknown')"
                )
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN starred INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    private companion object {
        const val TABLE = "recordings"
    }
}
