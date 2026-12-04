package io.github.joroizin.callrecorder.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import io.github.joroizin.callrecorder.service.CallInfoResolver

/**
 * Discovers call recordings saved by GrapheneOS's native Dialer under `Recordings/CallRecordings`.
 *
 * Supports two GrapheneOS-friendly access paths:
 * 1. Persisted SAF directory tree URI (`ACTION_OPEN_DOCUMENT_TREE`) — requires zero storage permissions.
 * 2. MediaStore audio query (`RELATIVE_PATH LIKE 'Recordings/CallRecordings%'`) — works seamlessly
 *    with GrapheneOS Storage Scopes or standard `READ_MEDIA_AUDIO`.
 */
object CallRecordingsScanner {

    /** Initial SAF URI hint pointing straight to `Internal Storage / Recordings / CallRecordings`. */
    fun initialCallRecordingsTreeUri(): Uri =
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Recordings/CallRecordings",
        )

    fun hasMediaAudioPermission(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPersistedTreeAccess(context: Context, treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val target = Uri.parse(treeUriString)
        return context.contentResolver.persistedUriPermissions.any { it.uri == target && it.isReadPermission }
    }

    fun scan(context: Context, settings: AppSettings): List<DiscoveredAudioFile> {
        val discovered = LinkedHashMap<String, RawEntry>()

        // 1. Primary: SAF tree selected by the user (e.g., Recordings/CallRecordings).
        val treeStr = settings.folderTreeUri
        if (!treeStr.isNullOrBlank() && hasPersistedTreeAccess(context, treeStr)) {
            scanDocumentTree(context, Uri.parse(treeStr), discovered)
        }

        // 2. Fallback / companion: MediaStore query scoped to Recordings/CallRecordings.
        if (discovered.isEmpty() && settings.useMediaStoreScan && hasMediaAudioPermission(context)) {
            scanMediaStore(context, discovered)
        }

        if (discovered.isEmpty()) return emptyList()

        return discovered.values.map { raw ->
            val parsed = FilenameParser.parse(raw.fileName)
            val durationMs = raw.durationMs.takeIf { it > 0L } ?: probeDurationMs(context, Uri.parse(raw.uri))
            val startedAt = parsed.startedAtMs ?: raw.lastModified.takeIf { it > 0L } ?: System.currentTimeMillis()
            val endedAt = startedAt + durationMs

            val callInfo = CallInfoResolver.lookup(context, startedAt, endedAt)
            val number = callInfo?.number ?: parsed.number
            val resolvedName = callInfo?.name
                ?: number?.let { CallInfoResolver.contactName(context, it) }
                ?: parsed.contactHint
            val direction = when {
                callInfo != null && callInfo.direction != Direction.UNKNOWN -> callInfo.direction
                else -> parsed.direction
            }

            DiscoveredAudioFile(
                uri = raw.uri,
                fileName = raw.fileName,
                mimeType = raw.mimeType,
                startedAt = startedAt,
                durationMs = durationMs,
                direction = direction,
                number = number,
                name = resolvedName,
                sizeBytes = raw.sizeBytes,
                lastModified = raw.lastModified,
            )
        }.sortedByDescending { it.startedAt }
    }

    private fun scanDocumentTree(
        context: Context,
        treeUri: Uri,
        out: MutableMap<String, RawEntry>,
    ) {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return
        scanTreeRecursive(context, treeUri, rootDocId, depth = 0, out = out)
    }

    private fun scanTreeRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        out: MutableMap<String, RawEntry>,
    ) {
        if (depth > 2) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (c.moveToNext()) {
                    val docId = if (idIdx >= 0) c.getString(idIdx) else continue
                    val displayName = if (nameIdx >= 0) c.getString(nameIdx) else continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) ?: "audio/*" else "audio/*"
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                    val lastMod = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanTreeRecursive(context, treeUri, docId, depth + 1, out)
                    } else if (FilenameParser.isAudioFile(displayName, mime) && size > 0L) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                        out[docUri] = RawEntry(
                            uri = docUri,
                            fileName = displayName,
                            mimeType = mime,
                            sizeBytes = size,
                            lastModified = lastMod,
                            durationMs = 0L,
                        )
                    }
                }
            }
        }.onFailure { e ->
            DiagLog.log("scan(SAF) failed: ${e.message}")
        }
    }

    private fun scanMediaStore(context: Context, out: MutableMap<String, RawEntry>) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("Recordings/CallRecordings%", "Recordings/Call Recordings%")

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Audio.Media.DATE_MODIFIED} DESC",
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val modIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val durIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

                while (c.moveToNext()) {
                    val id = c.getLong(idIdx)
                    val displayName = c.getString(nameIdx) ?: continue
                    val mime = c.getString(mimeIdx) ?: "audio/*"
                    val size = c.getLong(sizeIdx)
                    val lastModMs = c.getLong(modIdx) * 1000L
                    val durationMs = c.getLong(durIdx)
                    if (!FilenameParser.isAudioFile(displayName, mime) || size <= 0L) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                    out[uri] = RawEntry(
                        uri = uri,
                        fileName = displayName,
                        mimeType = mime,
                        sizeBytes = size,
                        lastModified = lastModMs,
                        durationMs = durationMs,
                    )
                }
            }
        }.onFailure { e ->
            DiagLog.log("scan(MediaStore) failed: ${e.message}")
        }
    }

    private fun probeDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class RawEntry(
        val uri: String,
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val lastModified: Long,
        val durationMs: Long,
    )
}
