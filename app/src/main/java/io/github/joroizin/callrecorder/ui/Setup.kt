package io.github.joroizin.callrecorder.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.app
import io.github.joroizin.callrecorder.data.CallRecordingsScanner
import java.io.File

data class SetupStatus(
    val folderSelected: Boolean,
    val mediaAudioGranted: Boolean,
    val callDetails: Boolean,
    val aiReady: Boolean,
) {
    /** Either a SAF folder or MediaStore/Storage Scopes access is enough to list GrapheneOS call recordings. */
    val hasRecordingsAccess: Boolean get() = folderSelected || mediaAudioGranted
    val ready: Boolean get() = hasRecordingsAccess
    val complete: Boolean get() = hasRecordingsAccess && callDetails && aiReady
}

private val CALL_DETAIL_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.READ_CONTACTS,
)

private fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

fun readSetupStatus(context: Context): SetupStatus {
    fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val settings = context.app.settings.flow.value
    val whisperOk = !settings.whisperModelPath.isNullOrBlank() && File(settings.whisperModelPath).exists()
    return SetupStatus(
        folderSelected = CallRecordingsScanner.hasPersistedTreeAccess(context, settings.folderTreeUri),
        mediaAudioGranted = CallRecordingsScanner.hasMediaAudioPermission(context),
        callDetails = CALL_DETAIL_PERMISSIONS.all(::granted),
        aiReady = whisperOk,
    )
}

fun persistFolderTree(context: Context, uri: Uri) {
    val resolver = context.contentResolver
    val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val granted = runCatching { resolver.takePersistableUriPermission(uri, rwFlags) }.isSuccess
    if (!granted) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
    val label = runCatching {
        DocumentsContract.getTreeDocumentId(uri)
            .substringAfter(':', uri.lastPathSegment ?: "CallRecordings")
    }.getOrDefault("Recordings/CallRecordings")

    context.app.settings.update {
        it.copy(folderTreeUri = uri.toString(), folderDisplayName = label)
    }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    )
}

/**
 * Setup checklist for GrapheneOS CallRecordings access, optional caller enrichment, and on-device AI models.
 */
@Composable
fun SetupCard(
    status: SetupStatus,
    onStatusChanged: () -> Unit,
    showCompleted: Boolean,
    modifier: Modifier = Modifier,
    onOpenAiSettings: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var requestedAt by remember { mutableLongStateOf(0L) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val instantDenial = result.values.any { !it } && SystemClock.elapsedRealtime() - requestedAt < 350
        if (instantDenial) openAppSettings(context)
        onStatusChanged()
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistFolderTree(context, uri)
            onStatusChanged()
        }
    }

    val requestPermissions = { permissions: Array<String> ->
        requestedAt = SystemClock.elapsedRealtime()
        permLauncher.launch(permissions)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (status.ready) MaterialTheme.colorScheme.surfaceContainerHigh
            else MaterialTheme.colorScheme.errorContainer
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = when {
                    !status.ready -> "Connect GrapheneOS CallRecordings"
                    !status.complete -> "Optional setup"
                    else -> "Setup complete"
                },
                style = MaterialTheme.typography.titleMedium,
            )

            if (showCompleted || !status.hasRecordingsAccess) {
                SetupRow(
                    done = status.hasRecordingsAccess,
                    required = true,
                    title = "Recordings/CallRecordings folder",
                    description = "Required. Select the native GrapheneOS CallRecordings folder (no broad storage " +
                        "permission needed), or grant Audio access with GrapheneOS Storage Scopes.",
                    action = "Choose folder",
                    onAction = { folderLauncher.launch(CallRecordingsScanner.initialCallRecordingsTreeUri()) },
                    secondaryAction = if (!status.mediaAudioGranted) "Use Storage Scopes" else null,
                    onSecondaryAction = { requestPermissions(arrayOf(audioPermission())) },
                )
            }

            if (showCompleted || !status.callDetails) {
                SetupRow(
                    done = status.callDetails,
                    required = false,
                    title = "Caller name & direction",
                    description = "Optional. Call log and contacts enrich GrapheneOS recordings with contact " +
                        "names and incoming/outgoing call direction.",
                    action = "Allow",
                    onAction = { requestPermissions(CALL_DETAIL_PERMISSIONS) },
                )
            }

            if (showCompleted || !status.aiReady) {
                SetupRow(
                    done = status.aiReady,
                    required = false,
                    title = "On-device AI models",
                    description = "Optional. Import local Whisper, LLM, and embedding models in Settings for " +
                        "offline transcription, call summaries, and natural-language Smart Search.",
                    action = "Configure AI",
                    onAction = { onOpenAiSettings?.invoke() },
                    showAction = onOpenAiSettings != null,
                )
            }

            if (onDismiss != null && status.ready && !status.complete) {
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Not now") }
            }
        }
    }
}

@Composable
private fun SetupRow(
    done: Boolean,
    required: Boolean,
    title: String,
    description: String,
    action: String,
    onAction: () -> Unit,
    showAction: Boolean = true,
    secondaryAction: String? = null,
    onSecondaryAction: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(20.dp), contentAlignment = Alignment.Center) {
            when {
                done -> Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = "Done",
                    tint = MaterialTheme.colorScheme.primary,
                )
                required -> Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = "Required",
                    tint = MaterialTheme.colorScheme.error,
                )
                else -> Box(
                    Modifier.size(16.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
            if (!done && showAction) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = onAction) { Text(action) }
                    if (secondaryAction != null) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = onSecondaryAction) { Text(secondaryAction) }
                    }
                }
            }
        }
    }
}
