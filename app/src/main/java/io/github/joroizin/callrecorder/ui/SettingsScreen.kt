package io.github.joroizin.callrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.ai.ModelSlot
import io.github.joroizin.callrecorder.app
import io.github.joroizin.callrecorder.data.CallRecordingsScanner
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.TranscriptionLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    status: SetupStatus,
    onStatusChanged: () -> Unit,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.app
    val store = app.settings
    val settings by store.flow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var importingSlot by remember { mutableStateOf<ModelSlot?>(null) }
    var pendingSlot by remember { mutableStateOf<ModelSlot?>(null) }
    var choosingLanguage by remember { mutableStateOf(false) }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistFolderTree(context, uri)
            onStatusChanged()
            Toast.makeText(context, "CallRecordings folder updated", Toast.LENGTH_SHORT).show()
        }
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = pendingSlot
        pendingSlot = null
        if (uri != null && slot != null) {
            importingSlot = slot
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { app.models.importModel(slot, uri) }
                }
                importingSlot = null
                result.onSuccess { imported ->
                    store.update { cur ->
                        when (slot) {
                            ModelSlot.WHISPER -> cur.copy(
                                whisperModelPath = imported.path,
                                whisperModelName = imported.displayName,
                            )
                            ModelSlot.LLM -> cur.copy(
                                llmModelPath = imported.path,
                                llmModelName = imported.displayName,
                            )
                            ModelSlot.EMBED -> cur.copy(
                                embedModelPath = imported.path,
                                embedModelName = imported.displayName,
                            )
                        }
                    }
                    onStatusChanged()
                    Toast.makeText(context, "Imported ${imported.displayName}", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Import failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            SectionTitle("GrapheneOS CallRecordings")
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Recordings folder", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = settings.folderDisplayName
                        ?: "Not selected yet. Choose Recordings/CallRecordings from your device storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        folderLauncher.launch(CallRecordingsScanner.initialCallRecordingsTreeUri())
                    }) {
                        Text(if (settings.folderTreeUri == null) "Choose folder" else "Change folder")
                    }
                    TextButton(onClick = {
                        app.coordinator.syncRecordingsAsync()
                        Toast.makeText(context, "Scanning CallRecordings…", Toast.LENGTH_SHORT).show()
                    }) { Text("Scan now") }
                }
            }
            SwitchRow(
                title = "Also scan MediaStore / Storage Scopes",
                description = "Fallback scan of Recordings/CallRecordings when Audio permission or GrapheneOS Storage Scopes is granted.",
                checked = settings.useMediaStoreScan,
            ) { v -> store.update { it.copy(useMediaStoreScan = v) } }

            SectionTitle("On-device AI models")
            Text(
                "Import quantized local model files from your phone storage. Nothing is downloaded or uploaded — the app has no internet permission.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            ModelSlotRow(
                slot = ModelSlot.WHISPER,
                hint = "GGML Whisper model (e.g. ggml-small-q5_1.bin or ggml-large-v3-turbo-q5_0.bin).",
                modelName = settings.whisperModelName,
                sizeBytes = app.models.fileSizeBytes(settings.whisperModelPath),
                importing = importingSlot == ModelSlot.WHISPER,
                onImport = {
                    pendingSlot = ModelSlot.WHISPER
                    modelPicker.launch(arrayOf("*/*"))
                },
                onRemove = {
                    app.models.deleteModel(settings.whisperModelPath)
                    store.update { it.copy(whisperModelPath = null, whisperModelName = null) }
                    onStatusChanged()
                },
            )

            ModelSlotRow(
                slot = ModelSlot.LLM,
                hint = "Quantized GGUF chat model for summaries (e.g. Qwen2.5-1.5B-Instruct-Q4_K_M.gguf or gemma-3-1b-it-Q4_K_M.gguf).",
                modelName = settings.llmModelName,
                sizeBytes = app.models.fileSizeBytes(settings.llmModelPath),
                importing = importingSlot == ModelSlot.LLM,
                onImport = {
                    pendingSlot = ModelSlot.LLM
                    modelPicker.launch(arrayOf("*/*"))
                },
                onRemove = {
                    app.models.deleteModel(settings.llmModelPath)
                    store.update { it.copy(llmModelPath = null, llmModelName = null) }
                    onStatusChanged()
                },
            )

            ModelSlotRow(
                slot = ModelSlot.EMBED,
                hint = "Optional GGUF embedding model for semantic Smart Search (e.g. multilingual-e5-small-q8_0.gguf or nomic-embed-text-v1.5.Q4_K_M.gguf).",
                modelName = settings.embedModelName,
                sizeBytes = app.models.fileSizeBytes(settings.embedModelPath),
                importing = importingSlot == ModelSlot.EMBED,
                onImport = {
                    pendingSlot = ModelSlot.EMBED
                    modelPicker.launch(arrayOf("*/*"))
                },
                onRemove = {
                    app.models.deleteModel(settings.embedModelPath)
                    store.update { it.copy(embedModelPath = null, embedModelName = null) }
                    onStatusChanged()
                },
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { choosingLanguage = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Transcription language", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Auto-detect works for multilingual calls; choosing a specific language improves accuracy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    settings.transcriptionLanguage.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            SwitchRow(
                title = "Auto-process new recordings",
                description = "Automatically transcribe, summarize, and index newly discovered calls in the background.",
                checked = settings.autoProcessNewCalls,
            ) { v -> store.update { it.copy(autoProcessNewCalls = v) } }

            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                FilledTonalButton(
                    enabled = settings.hasWhisperModel || settings.hasLlmModel,
                    onClick = {
                        val queued = app.coordinator.enqueueAllUnprocessed()
                        Toast.makeText(
                            context,
                            if (queued == 0) "All calls are already processed" else "Queued $queued call(s) for AI processing",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) { Text("Process all unprocessed calls") }
            }

            SectionTitle("Setup")
            SetupCard(
                status = status,
                onStatusChanged = onStatusChanged,
                showCompleted = true,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            SectionTitle("Privacy")
            Text(
                "Call Notes does not record audio, holds no microphone or accessibility permissions, and has no internet permission. " +
                    "It reads recordings made by GrapheneOS's native Dialer and runs Whisper, LLM summarization, and Smart Search completely on-device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            SectionTitle("Troubleshooting")
            Text(
                "Diagnostic log",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenDiagnostics)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
    }

    if (choosingLanguage) {
        AlertDialog(
            onDismissRequest = { choosingLanguage = false },
            title = { Text("Transcription language") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TranscriptionLanguage.entries.forEach { lang ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = lang == settings.transcriptionLanguage,
                                    role = Role.RadioButton,
                                    onClick = {
                                        store.update { it.copy(transcriptionLanguage = lang) }
                                        choosingLanguage = false
                                    },
                                )
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = lang == settings.transcriptionLanguage, onClick = null)
                            Text(
                                text = lang.label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingLanguage = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ModelSlotRow(
    slot: ModelSlot,
    hint: String,
    modelName: String?,
    sizeBytes: Long,
    importing: Boolean,
    onImport: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(slot.label, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = if (modelName != null && sizeBytes > 0L) {
                "$modelName (${formatSizeMb(sizeBytes)})"
            } else {
                hint
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (modelName != null && sizeBytes > 0L) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (importing) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Text("Importing model…", style = MaterialTheme.typography.bodySmall)
            } else {
                FilledTonalButton(onClick = onImport) {
                    Text(if (modelName == null) "Import model" else "Replace")
                }
                if (modelName != null) {
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0) else String.format("%.0f MB", mb)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(DiagLog.read()) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostic log") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Call Notes log", text))
                        Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        DiagLog.clear()
                        text = ""
                    }) { Text("Clear") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "Technical events only: folder sync and on-device AI processing stages. No phone numbers or call contents.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider()
            Text(
                text = text.ifEmpty { "Nothing logged yet." },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                softWrap = false,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(16.dp),
            )
        }
    }
}
