package io.github.joroizin.callrecorder.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.service.ShizukuAccess
import io.github.joroizin.callrecorder.service.ShizukuAccess.State

private const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"

// ---- the two ways of recording, explained ------------------------------------------------------

/** Explains standard and high quality recording, each with a picture of its signal path. */
@Composable
fun QualityExplainer(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MethodCard(
            title = "Standard quality",
            tag = "Works out of the box",
            summary = "The phone's microphone records the call. You are clear, but the other person is only " +
                "what the microphone picks up from the earpiece: faint on the phone, better on speaker, " +
                "and almost missing on a headset.",
            picture = "Diagram: the other person's voice comes out of the earpiece and travels through the air " +
                "to the microphone, which also hears you directly. The microphone feeds the recording.",
        ) { StandardQualityDiagram() }
        MethodCard(
            title = "High quality",
            tag = "Needs Shizuku",
            summary = "The call audio is recorded inside the phone, before it ever becomes sound. Both sides " +
                "are equally clear, whether you use the earpiece, the speaker or a headset.",
            picture = "Diagram: the other person's voice and yours both go into the call audio inside the " +
                "phone, which feeds the recording directly.",
        ) { HighQualityDiagram() }
    }
}

@Composable
private fun MethodCard(title: String, tag: String, summary: String, picture: String, diagram: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    tag,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            // The picture is one image to a screen reader, not a pile of loose labels.
            Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = picture }) { diagram() }
            Text(summary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val COLUMN_GAP = 12.dp

private enum class Link { NONE, SOLID, AIR }

@Composable
private fun StandardQualityDiagram() {
    Column {
        Sources()
        Links(left = Link.SOLID, right = Link.SOLID, rightHead = false)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            Node("Earpiece", Modifier.weight(1f))
            // Your own voice goes straight past the earpiece.
            val color = MaterialTheme.colorScheme.outline
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                line(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), dashed = false)
            }
        }
        Links(left = Link.AIR, right = Link.SOLID, height = 34.dp, leftLabel = "through the air")
        Node("Microphone", Modifier.fillMaxWidth())
        Links(center = Link.SOLID)
        Node("Recording", Modifier.fillMaxWidth(), sub = "You: clear  ·  Other person: faint", result = true)
    }
}

@Composable
private fun HighQualityDiagram() {
    Column {
        Sources()
        Links(left = Link.SOLID, right = Link.SOLID)
        Node("Call audio inside the phone", Modifier.fillMaxWidth())
        Links(center = Link.SOLID)
        Node("Recording", Modifier.fillMaxWidth(), sub = "Both sides clear", result = true)
    }
}

@Composable
private fun Sources() {
    Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
        Node("Other person", Modifier.weight(1f), person = true)
        Node("You", Modifier.weight(1f), person = true)
    }
}

@Composable
private fun Node(
    text: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    person: Boolean = false,
    result: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (person) 50 else 20)
    val container = when {
        result -> scheme.primaryContainer
        person -> Color.Transparent
        else -> scheme.surfaceContainerLowest
    }
    Column(
        modifier
            .clip(shape)
            .background(container)
            .then(if (person) Modifier.border(1.5.dp, scheme.outline, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (result) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub != null) {
            Text(
                sub,
                style = MaterialTheme.typography.labelSmall,
                color = if (result) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * The arrows between two rows of a diagram: one under each of the two columns, or a single one
 * in the middle. An [Link.AIR] arrow is dashed: sound travelling through the air, where most of
 * the other person's voice is lost.
 */
@Composable
private fun Links(
    left: Link = Link.NONE,
    right: Link = Link.NONE,
    center: Link = Link.NONE,
    height: Dp = 22.dp,
    rightHead: Boolean = true,
    leftLabel: String? = null,
) {
    val wire = MaterialTheme.colorScheme.outline
    val air = MaterialTheme.colorScheme.tertiary
    BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
        val columnCentre = (maxWidth - COLUMN_GAP) / 4
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val leftX = columnCentre.toPx()
            fun arrow(link: Link, x: Float, head: Boolean) {
                if (link == Link.NONE) return
                val color = if (link == Link.AIR) air else wire
                // Stop short of the row below so that the arrowhead does not touch it.
                val end = size.height - if (head) 2.dp.toPx() else 0f
                line(color, Offset(x, 0f), Offset(x, end), dashed = link == Link.AIR)
                if (head) {
                    val h = 5.dp.toPx()
                    line(color, Offset(x - h, end - h), Offset(x, end), dashed = false)
                    line(color, Offset(x + h, end - h), Offset(x, end), dashed = false)
                }
            }
            arrow(left, leftX, head = true)
            arrow(right, size.width - leftX, head = rightHead)
            arrow(center, size.width / 2, head = true)
        }
        if (leftLabel != null) {
            Text(
                leftLabel,
                style = MaterialTheme.typography.labelSmall,
                color = air,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = columnCentre + 8.dp),
            )
        }
    }
}

private fun DrawScope.line(color: Color, from: Offset, to: Offset, dashed: Boolean) {
    drawLine(
        color = color,
        start = from,
        end = to,
        strokeWidth = 1.5.dp.toPx(),
        cap = StrokeCap.Round,
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())) else null,
    )
}

// ---- setting up high quality -------------------------------------------------------------------

/**
 * The extra setup that high quality recording needs, as three steps with the next one offering a
 * button. Shown under the switch once it is on.
 */
@Composable
fun HighQualitySetupCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Shizuku is installed and started outside this app, so look again whenever we come back,
    // and whenever Shizuku itself reports a change.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val changes by ShizukuAccess.changes.collectAsStateWithLifecycle()
    val state = remember(resumes, changes) { ShizukuAccess.state(context) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                if (state == State.READY) "High quality is ready" else "One-time setup: Shizuku",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "Android only lets the system itself read call audio. Shizuku is a free, open-source app " +
                    "that lets Call Recorder do that with the same rights a computer has over a USB cable (adb).",
                style = MaterialTheme.typography.bodySmall,
            )
            Step(
                done = state != State.NOT_INSTALLED,
                title = "1. Install Shizuku",
                description = "From its official website or from Google Play.",
                action = "Get Shizuku".takeIf { state == State.NOT_INSTALLED },
                onAction = { openUrl(context, SHIZUKU_DOWNLOAD) },
            )
            Step(
                done = state == State.NOT_ALLOWED || state == State.READY,
                title = "2. Start Shizuku",
                description = "Open Shizuku and follow “Start via Wireless debugging”. This needs Wi-Fi and " +
                    "Android's developer options, and has to be done again every time the phone restarts.",
                action = "Open Shizuku".takeIf { state == State.NOT_RUNNING },
                onAction = { openShizuku(context) },
            )
            Step(
                done = state == State.READY,
                title = "3. Allow Call Recorder",
                description = "Shizuku asks once whether Call Recorder may use it.",
                action = "Allow".takeIf { state == State.NOT_ALLOWED },
                onAction = {
                    if (!ShizukuAccess.requestPermission()) {
                        Toast.makeText(context, "Shizuku did not respond", Toast.LENGTH_SHORT).show()
                    }
                },
            )
            Text(
                "Whenever Shizuku is not running, calls are recorded in standard quality exactly as before, so no " +
                    "call is lost. While a call is being recorded, the app and its notification show which " +
                    "quality is in use, and high quality recordings are marked in the list.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Good to know: an app you allow in Shizuku gets far-reaching access to the phone, so only allow " +
                    "apps you trust. Call Recorder uses it for one thing, reading call audio during a call.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Step(done: Boolean, title: String, description: String, action: String?, onAction: () -> Unit) {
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
            if (action != null) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onAction) { Text(action) }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}

private fun openShizuku(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(ShizukuAccess.SHIZUKU_PACKAGE)
    if (launch != null) {
        context.startActivity(launch)
    } else {
        Toast.makeText(context, "Open the Shizuku app from your app list", Toast.LENGTH_LONG).show()
    }
}
