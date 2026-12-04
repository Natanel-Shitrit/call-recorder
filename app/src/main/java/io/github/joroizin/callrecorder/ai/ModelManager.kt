package io.github.joroizin.callrecorder.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

enum class ModelSlot(val prefix: String, val label: String) {
    WHISPER("whisper", "Whisper (Transcription)"),
    LLM("llm", "LLM (Summarization)"),
    EMBED("embed", "Embeddings (Smart Search)"),
}

data class ImportedModel(
    val path: String,
    val displayName: String,
    val sizeBytes: Long,
)

/**
 * Manages local on-device AI model files inside app-private storage (`filesDir/models/`).
 * Models are imported locally via Android's document picker so the app needs zero internet access.
 */
class ModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "models").apply { mkdirs() }

    fun importModel(slot: ModelSlot, sourceUri: Uri): ImportedModel {
        val displayName = queryDisplayName(sourceUri) ?: "${slot.prefix}_model.bin"
        val safeName = sanitize(displayName)
        val target = File(dir, "${slot.prefix}_$safeName")
        val tmp = File(dir, "${slot.prefix}_$safeName.tmp")

        // Copy atomically into app storage so native C++ engines can mmap the file directly.
        appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
            tmp.outputStream().use { output ->
                input.copyTo(output, bufferSize = 256 * 1024)
            }
        } ?: error("Could not read selected model file.")

        if (!tmp.renameTo(target)) {
            tmp.delete()
            error("Could not save imported model file.")
        }

        // Remove older models in the same slot so storage does not grow unbounded.
        dir.listFiles()?.forEach { existing ->
            if (existing.name.startsWith("${slot.prefix}_") && existing.absolutePath != target.absolutePath) {
                existing.delete()
            }
        }

        return ImportedModel(
            path = target.absolutePath,
            displayName = displayName,
            sizeBytes = target.length(),
        )
    }

    fun deleteModel(path: String?) {
        if (path.isNullOrBlank()) return
        val file = File(path)
        if (file.exists() && file.parentFile?.canonicalPath == dir.canonicalPath) {
            file.delete()
        }
    }

    fun fileSizeBytes(path: String?): Long =
        path?.takeIf { it.isNotBlank() }?.let { File(it).takeIf(File::exists)?.length() } ?: 0L

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun sanitize(name: String): String =
        name.map { if (it.isLetterOrDigit() || it in "._-") it else '_' }
            .joinToString("")
            .take(80)
            .ifBlank { "model.bin" }
}
