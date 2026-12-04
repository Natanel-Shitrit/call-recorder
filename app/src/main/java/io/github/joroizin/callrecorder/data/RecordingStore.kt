package io.github.joroizin.callrecorder.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

enum class Direction { INCOMING, OUTGOING, UNKNOWN }

enum class AiStatus {
    PENDING,
    TRANSCRIBING,
    SUMMARIZING,
    EMBEDDING,
    READY,
    FAILED,
}

data class TranscriptSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class TranscriptChunk(
    val id: Long = 0L,
    val recordingId: Long,
    val chunkIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val embedding: FloatArray? = null,
)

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
    val aiStatus: AiStatus = AiStatus.PENDING,
    val aiError: String? = null,
    val language: String? = null,
    val transcript: String? = null,
    val segments: List<TranscriptSegment> = emptyList(),
    val summary: String? = null,
    val keyPoints: List<String> = emptyList(),
) {
    val contentUri: Uri get() = Uri.parse(uri)

    val title: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: number?.takeIf { it.isNotBlank() }
            ?: fileName.substringBeforeLast('.')
}

object SegmentJson {
    fun encode(segments: List<TranscriptSegment>): String {
        val array = JSONArray()
        for (s in segments) {
            array.put(
                JSONObject()
                    .put("t", s.text)
                    .put("s", s.startMs)
                    .put("e", s.endMs)
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<TranscriptSegment> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val text = obj.optString("t", "").trim()
                    if (text.isNotEmpty()) {
                        add(
                            TranscriptSegment(
                                text = text,
                                startMs = obj.optLong("s", 0L).coerceAtLeast(0L),
                                endMs = obj.optLong("e", 0L).coerceAtLeast(0L),
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}

object VectorCodec {
    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-12f) return vec.copyOf()
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-12) 0f else (dot / denom).toFloat()
    }

    fun encode(vec: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vec.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vec) buf.putFloat(v)
        return buf.array()
    }

    fun decode(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.isEmpty() || bytes.size % 4 != 0) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = bytes.size / 4
        return FloatArray(count) { buf.getFloat() }
    }
}

/**
 * Local SQLite index over GrapheneOS native call recordings, plus on-device AI transcripts,
 * summaries, timestamped chunks, and vector embeddings for natural-language Smart Search.
 */
class RecordingStore(context: Context) {
    private val db = Db(context.applicationContext)
    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> = _recordings

    init {
        db.writableDatabase
        reload()
    }

    /**
     * Synchronizes the SQLite index with the current list of audio files found in
     * `Recordings/CallRecordings`. Existing AI results are preserved for unchanged files.
     *
     * @return IDs of newly added recordings.
     */
    @Synchronized
    fun syncDiscovered(files: List<DiscoveredAudioFile>): List<Long> {
        val wdb = db.writableDatabase
        val existingByUri = HashMap<String, ExistingMeta>()
        wdb.rawQuery("SELECT id, uri, last_modified, size_bytes, name, number, direction FROM $TABLE", null).use { c ->
            while (c.moveToNext()) {
                existingByUri[c.getString(1)] = ExistingMeta(
                    id = c.getLong(0),
                    lastModified = c.getLong(2),
                    sizeBytes = c.getLong(3),
                    name = c.getString(4),
                    number = c.getString(5),
                    direction = runCatching { Direction.valueOf(c.getString(6)) }.getOrDefault(Direction.UNKNOWN),
                )
            }
        }

        val seenUris = HashSet<String>(files.size)
        val newIds = ArrayList<Long>()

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
                        put("ai_status", AiStatus.PENDING.name)
                    })
                    newIds += id
                    refreshFtsRow(wdb, id)
                } else {
                    val contentChanged = existing.lastModified != file.lastModified || existing.sizeBytes != file.sizeBytes
                    val needsMetadataFill = (existing.name.isNullOrBlank() && !file.name.isNullOrBlank()) ||
                        (existing.number.isNullOrBlank() && !file.number.isNullOrBlank()) ||
                        (existing.direction == Direction.UNKNOWN && file.direction != Direction.UNKNOWN)

                    if (contentChanged || needsMetadataFill) {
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
                            if (contentChanged) {
                                put("started_at", file.startedAt)
                                put("ai_status", AiStatus.PENDING.name)
                                putNull("ai_error")
                            }
                        }
                        wdb.update(TABLE, cv, "id = ?", arrayOf(existing.id.toString()))
                        refreshFtsRow(wdb, existing.id)
                    }
                }
            }

            // Remove index rows whose underlying file was deleted from CallRecordings.
            for ((uri, meta) in existingByUri) {
                if (uri !in seenUris) {
                    deleteRowInternal(wdb, meta.id)
                }
            }

            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        reload()
        return newIds
    }

    @Synchronized
    fun getById(id: Long): Recording? = _recordings.value.firstOrNull { it.id == id }

    @Synchronized
    fun updateAiStatus(id: Long, status: AiStatus, error: String? = null) {
        db.writableDatabase.update(
            TABLE,
            ContentValues().apply {
                put("ai_status", status.name)
                if (error != null) put("ai_error", error) else putNull("ai_error")
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        reload()
    }

    @Synchronized
    fun saveTranscription(
        id: Long,
        language: String?,
        transcript: String,
        segments: List<TranscriptSegment>,
        nextStatus: AiStatus,
    ) {
        val wdb = db.writableDatabase
        wdb.beginTransaction()
        try {
            wdb.update(
                TABLE,
                ContentValues().apply {
                    put("language", language)
                    put("transcript", transcript)
                    put("segments_json", SegmentJson.encode(segments))
                    put("ai_status", nextStatus.name)
                    putNull("ai_error")
                },
                "id = ?",
                arrayOf(id.toString()),
            )
            refreshFtsRow(wdb, id)
            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        reload()
    }

    @Synchronized
    fun saveSummary(
        id: Long,
        summary: String,
        keyPoints: List<String>,
        nextStatus: AiStatus,
    ) {
        val wdb = db.writableDatabase
        wdb.beginTransaction()
        try {
            wdb.update(
                TABLE,
                ContentValues().apply {
                    put("summary", summary)
                    put("key_points", keyPoints.joinToString("\n"))
                    put("ai_status", nextStatus.name)
                    putNull("ai_error")
                },
                "id = ?",
                arrayOf(id.toString()),
            )
            refreshFtsRow(wdb, id)
            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        reload()
    }

    @Synchronized
    fun saveChunks(recordingId: Long, chunks: List<TranscriptChunk>, finalStatus: AiStatus = AiStatus.READY) {
        val wdb = db.writableDatabase
        wdb.beginTransaction()
        try {
            wdb.delete(CHUNKS_TABLE, "recording_id = ?", arrayOf(recordingId.toString()))
            for (chunk in chunks) {
                wdb.insertOrThrow(CHUNKS_TABLE, null, ContentValues().apply {
                    put("recording_id", recordingId)
                    put("chunk_index", chunk.chunkIndex)
                    put("start_ms", chunk.startMs)
                    put("end_ms", chunk.endMs)
                    put("text", chunk.text)
                    val vec = chunk.embedding
                    if (vec != null && vec.isNotEmpty()) {
                        put("embedding", VectorCodec.encode(VectorCodec.l2Normalize(vec)))
                    } else {
                        putNull("embedding")
                    }
                })
            }
            wdb.update(
                TABLE,
                ContentValues().apply {
                    put("ai_status", finalStatus.name)
                    putNull("ai_error")
                },
                "id = ?",
                arrayOf(recordingId.toString()),
            )
            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        reload()
    }

    @Synchronized
    fun loadAllChunks(): List<TranscriptChunk> {
        val out = ArrayList<TranscriptChunk>()
        db.readableDatabase.rawQuery(
            "SELECT id, recording_id, chunk_index, start_ms, end_ms, text, embedding FROM $CHUNKS_TABLE ORDER BY recording_id, chunk_index",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out += TranscriptChunk(
                    id = c.getLong(0),
                    recordingId = c.getLong(1),
                    chunkIndex = c.getInt(2),
                    startMs = c.getLong(3),
                    endMs = c.getLong(4),
                    text = c.getString(5),
                    embedding = VectorCodec.decode(c.getBlob(6)),
                )
            }
        }
        return out
    }

    @Synchronized
    fun delete(id: Long) {
        val wdb = db.writableDatabase
        wdb.beginTransaction()
        try {
            deleteRowInternal(wdb, id)
            wdb.setTransactionSuccessful()
        } finally {
            wdb.endTransaction()
        }
        reload()
    }

    private fun deleteRowInternal(wdb: SQLiteDatabase, id: Long) {
        wdb.delete(CHUNKS_TABLE, "recording_id = ?", arrayOf(id.toString()))
        wdb.delete(TABLE, "id = ?", arrayOf(id.toString()))
        runCatching { wdb.delete(FTS_TABLE, "recording_id = ?", arrayOf(id.toString())) }
    }

    private fun refreshFtsRow(wdb: SQLiteDatabase, id: Long) {
        runCatching {
            wdb.delete(FTS_TABLE, "recording_id = ?", arrayOf(id.toString()))
            wdb.rawQuery(
                "SELECT file_name, name, number, summary, key_points, transcript FROM $TABLE WHERE id = ?",
                arrayOf(id.toString()),
            ).use { c ->
                if (c.moveToFirst()) {
                    val title = c.getString(1)?.takeIf { it.isNotBlank() }
                        ?: c.getString(2)?.takeIf { it.isNotBlank() }
                        ?: c.getString(0)
                    wdb.insert(FTS_TABLE, null, ContentValues().apply {
                        put("recording_id", id.toString())
                        put("title", title)
                        put("number", c.getString(2) ?: "")
                        put("summary", c.getString(3) ?: "")
                        put("key_points", c.getString(4) ?: "")
                        put("transcript", c.getString(5) ?: "")
                    })
                }
            }
        }
    }

    private fun reload() {
        val list = ArrayList<Recording>()
        db.readableDatabase.rawQuery(
            "SELECT id, uri, file_name, mime_type, started_at, duration_ms, direction, number, name, " +
                "size_bytes, last_modified, ai_status, ai_error, language, transcript, segments_json, " +
                "summary, key_points FROM $TABLE ORDER BY started_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val rawPoints = c.getString(17).orEmpty()
                val points = rawPoints.lines().map { it.trim() }.filter { it.isNotEmpty() }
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
                    aiStatus = runCatching { AiStatus.valueOf(c.getString(11)) }.getOrDefault(AiStatus.PENDING),
                    aiError = c.getString(12),
                    language = c.getString(13),
                    transcript = c.getString(14),
                    segments = SegmentJson.decode(c.getString(15)),
                    summary = c.getString(16),
                    keyPoints = points,
                )
            }
        }
        _recordings.value = list
    }

    private data class ExistingMeta(
        val id: Long,
        val lastModified: Long,
        val sizeBytes: Long,
        val name: String?,
        val number: String?,
        val direction: Direction,
    )

    private class Db(context: Context) : SQLiteOpenHelper(context, "call_notes.db", null, 1) {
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
                    "ai_status TEXT NOT NULL DEFAULT 'PENDING', " +
                    "ai_error TEXT, " +
                    "language TEXT, " +
                    "transcript TEXT, " +
                    "segments_json TEXT, " +
                    "summary TEXT, " +
                    "key_points TEXT)"
            )
            db.execSQL(
                "CREATE TABLE $CHUNKS_TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "recording_id INTEGER NOT NULL, " +
                    "chunk_index INTEGER NOT NULL, " +
                    "start_ms INTEGER NOT NULL, " +
                    "end_ms INTEGER NOT NULL, " +
                    "text TEXT NOT NULL, " +
                    "embedding BLOB)"
            )
            db.execSQL("CREATE INDEX idx_chunks_recording ON $CHUNKS_TABLE(recording_id)")
            runCatching {
                db.execSQL(
                    "CREATE VIRTUAL TABLE $FTS_TABLE USING fts5(" +
                        "recording_id UNINDEXED, title, number, summary, key_points, transcript)"
                )
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private companion object {
        const val TABLE = "recordings"
        const val CHUNKS_TABLE = "transcript_chunks"
        const val FTS_TABLE = "recordings_fts"
    }
}
