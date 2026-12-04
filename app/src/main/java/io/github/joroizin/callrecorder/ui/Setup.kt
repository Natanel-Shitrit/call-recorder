package io.github.joroizin.callrecorder.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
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

data class SetupStatus(
    val callDetails: Boolean,
) {
    val ready: Boolean get() = true
    val complete: Boolean get() = callDetails
}

private val CALL_DETAIL_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.READ_CONTACTS,
)

fun readSetupStatus(context: Context): SetupStatus {
    fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    return SetupStatus(
        callDetails = CALL_DETAIL_PERMISSIONS.all(::granted),
    )
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    )
}

@Composable
fun SetupCard(
    status: SetupStatus,
    onStatusChanged: () -> Unit,
    showCompleted: Boolean,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var requestedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val instantDenial = result.values.any { !it } && SystemClock.elapsedRealtime() - requestedAt < 350
        if (instantDenial) openAppSettings(context)
        onStatusChanged()
    }
    val request = { permissions: Array<String> ->
        requestedAt = SystemClock.elapsedRealtime()
        launcher.launch(permissions)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = if (!status.complete) "Optional setup" else "Setup complete",
                style = MaterialTheme.typography.titleMedium,
            )
            if (showCompleted || !status.callDetails) {
                SetupRow(
                    done = status.callDetails,
                    title = "Caller name & direction",
                    description = "Optional. Call log and contacts are used to label each recording with the " +
                        "caller's name, number, and call direction.",
                    action = "Allow",
                    onAction = { request(CALL_DETAIL_PERMISSIONS) },
                )
            }
            if (onDismiss != null && !status.complete) {
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Not now") }
            }
        }
    }
}

@Composable
private fun SetupRow(
    done: Boolean,
    title: String,
    description: String,
    action: String,
    onAction: () -> Unit,
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(20.dp), contentAlignment = Alignment.Center) {
            if (done) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = "Done",
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Box(Modifier.size(16.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
            if (!done) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onAction) { Text(action) }
            }
        }
    }
}
