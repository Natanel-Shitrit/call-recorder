package io.github.joroizin.callrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.data.Direction
import io.github.joroizin.callrecorder.data.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeOption(val code: String, val label: String) {
    A_TEAL_WITH_TOGGLE("1A", "1A · Teal + Dynamic toggle"),
    B_DYNAMIC_ONLY("1B", "1B · Dynamic only"),
    C_TEAL_ALWAYS("1C", "1C · Teal always"),
}

enum class AppearanceMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class ListStyleOption(val code: String, val label: String) {
    A_GROUPED_CARDS("2A", "2A · Grouped day cards"),
    B_FLOATING_CARDS("2B", "2B · Floating cards"),
    C_MINIMAL_FLAT("2C", "2C · Minimal flat"),
}

enum class AvatarStyleOption(val code: String, val label: String) {
    ICON("Avatar 1", "Direction icon"),
    INITIALS("Avatar 2", "Initials + badge"),
}

enum class TopBarStyleOption(val code: String, val label: String) {
    A_LARGE_COLLAPSING("3A", "3A · Large collapsing"),
    B_SEARCH_PILL("3B", "3B · Search pill"),
    C_COMPACT("3C", "3C · Compact bar"),
}

enum class PlaybackStyleOption(val code: String, val label: String) {
    A_INLINE_PLUS_MINI("4A", "4A · Inline + mini-player"),
    B_INLINE_ONLY("4B", "4B · Inline only"),
    C_BOTTOM_SHEET("4C", "4C · Bottom sheet player"),
}

enum class ActionsDeleteOption(val code: String, val label: String) {
    A_STRIP_AND_SHEET("5A", "5A · Action strip + Delete sheet"),
    B_STRIP_AND_DIALOG("5B", "5B · Action strip + Delete dialog"),
}

enum class SetupEmptyOption(val code: String, val label: String) {
    A_WELCOME_HERO("6A", "6A · Welcome hero + empty"),
    B_COMPACT_CARD("6B", "6B · Compact setup card"),
}

enum class SettingsStyleOption(val code: String, val label: String) {
    A_GROUPED_CARDS("7A", "7A · Grouped cards"),
    B_LIGHT_REFRESH("7B", "7B · Light flat refresh"),
}

enum class MotionStyleOption(val code: String, val label: String) {
    A_COHESIVE("8A", "8A · Cohesive motion"),
    B_MINIMAL("8B", "8B · Minimal motion"),
}

enum class PreviewDataMode(val label: String) {
    REAL("Real data"),
    DEMO_CALLS("Demo calls"),
    FIRST_RUN("First-run setup"),
    EMPTY("Empty state"),
}

@Immutable
data class UiStyleConfig(
    val themeOption: ThemeOption = ThemeOption.A_TEAL_WITH_TOGGLE,
    val appearanceOverride: AppearanceMode = AppearanceMode.SYSTEM,
    val listStyle: ListStyleOption = ListStyleOption.A_GROUPED_CARDS,
    val avatarStyle: AvatarStyleOption = AvatarStyleOption.ICON,
    val topBarStyle: TopBarStyleOption = TopBarStyleOption.A_LARGE_COLLAPSING,
    val showFilterChips: Boolean = true,
    val playbackStyle: PlaybackStyleOption = PlaybackStyleOption.A_INLINE_PLUS_MINI,
    val actionsDeleteStyle: ActionsDeleteOption = ActionsDeleteOption.A_STRIP_AND_SHEET,
    val setupEmptyStyle: SetupEmptyOption = SetupEmptyOption.A_WELCOME_HERO,
    val settingsStyle: SettingsStyleOption = SettingsStyleOption.A_GROUPED_CARDS,
    val motionStyle: MotionStyleOption = MotionStyleOption.A_COHESIVE,
    val previewData: PreviewDataMode = PreviewDataMode.REAL,
) {
    fun selectionSummary(): String = buildString {
        append(themeOption.code)
        append(", ")
        append(listStyle.code)
        append(" (").append(avatarStyle.label).append(")")
        append(", ")
        append(topBarStyle.code)
        append(if (showFilterChips) " + Filter chips" else " (No filter chips)")
        append(", ")
        append(playbackStyle.code)
        append(", ")
        append(actionsDeleteStyle.code)
        append(", ")
        append(setupEmptyStyle.code)
        append(", ")
        append(settingsStyle.code)
        append(", ")
        append(motionStyle.code)
    }
}

class UiStyleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ui_playground", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<UiStyleConfig> = _flow

    private fun <T : Enum<T>> readEnum(key: String, default: T, values: Array<T>): T {
        val name = prefs.getString(key, null) ?: return default
        return values.firstOrNull { it.name == name } ?: default
    }

    private fun load(): UiStyleConfig {
        val d = UiStyleConfig()
        return UiStyleConfig(
            themeOption = readEnum("themeOption", d.themeOption, ThemeOption.entries.toTypedArray()),
            appearanceOverride = readEnum("appearanceOverride", d.appearanceOverride, AppearanceMode.entries.toTypedArray()),
            listStyle = readEnum("listStyle", d.listStyle, ListStyleOption.entries.toTypedArray()),
            avatarStyle = readEnum("avatarStyle", d.avatarStyle, AvatarStyleOption.entries.toTypedArray()),
            topBarStyle = readEnum("topBarStyle", d.topBarStyle, TopBarStyleOption.entries.toTypedArray()),
            showFilterChips = prefs.getBoolean("showFilterChips", d.showFilterChips),
            playbackStyle = readEnum("playbackStyle", d.playbackStyle, PlaybackStyleOption.entries.toTypedArray()),
            actionsDeleteStyle = readEnum("actionsDeleteStyle", d.actionsDeleteStyle, ActionsDeleteOption.entries.toTypedArray()),
            setupEmptyStyle = readEnum("setupEmptyStyle", d.setupEmptyStyle, SetupEmptyOption.entries.toTypedArray()),
            settingsStyle = readEnum("settingsStyle", d.settingsStyle, SettingsStyleOption.entries.toTypedArray()),
            motionStyle = readEnum("motionStyle", d.motionStyle, MotionStyleOption.entries.toTypedArray()),
            previewData = readEnum("previewData", d.previewData, PreviewDataMode.entries.toTypedArray()),
        )
    }

    @Synchronized
    fun update(transform: (UiStyleConfig) -> UiStyleConfig) {
        val next = transform(_flow.value)
        prefs.edit()
            .putString("themeOption", next.themeOption.name)
            .putString("appearanceOverride", next.appearanceOverride.name)
            .putString("listStyle", next.listStyle.name)
            .putString("avatarStyle", next.avatarStyle.name)
            .putString("topBarStyle", next.topBarStyle.name)
            .putBoolean("showFilterChips", next.showFilterChips)
            .putString("playbackStyle", next.playbackStyle.name)
            .putString("actionsDeleteStyle", next.actionsDeleteStyle.name)
            .putString("setupEmptyStyle", next.setupEmptyStyle.name)
            .putString("settingsStyle", next.settingsStyle.name)
            .putString("motionStyle", next.motionStyle.name)
            .putString("previewData", next.previewData.name)
            .apply()
        _flow.value = next
    }

    fun resetToRecommended() {
        update { UiStyleConfig(previewData = it.previewData, appearanceOverride = it.appearanceOverride) }
    }
}

object DemoRecordings {
    fun build(nowMs: Long = System.currentTimeMillis()): List<Recording> {
        val hour = 3_600_000L
        val day = 86_400_000L
        return listOf(
            Recording(
                id = -1L,
                uri = "content://demo/call_1",
                fileName = "2026-12-04_16-20-11_Maya_Cohen.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - 2 * hour,
                durationMs = 264_000L, // 4:24
                direction = Direction.INCOMING,
                number = "+1 555-0148",
                name = "Maya Cohen",
                sizeBytes = 1_056_000L,
                lastModified = nowMs - 2 * hour,
            ),
            Recording(
                id = -2L,
                uri = "content://demo/call_2",
                fileName = "2026-12-04_11-05-40_Dental_Clinic.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - 5 * hour,
                durationMs = 83_000L, // 1:23
                direction = Direction.OUTGOING,
                number = "+1 555-0192",
                name = "Harbor Dental",
                sizeBytes = 340_000L,
                lastModified = nowMs - 5 * hour,
            ),
            Recording(
                id = -3L,
                uri = "content://demo/call_3",
                fileName = "2026-12-03_18-42-05_+15550177.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - day - hour,
                durationMs = 45_000L, // 0:45
                direction = Direction.INCOMING,
                number = "+1 555-0177",
                name = null,
                sizeBytes = 188_000L,
                lastModified = nowMs - day - hour,
            ),
            Recording(
                id = -4L,
                uri = "content://demo/call_4",
                fileName = "2026-12-03_14-10-19_Alex_Rivera.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - day - 4 * hour,
                durationMs = 868_000L, // 14:28
                direction = Direction.OUTGOING,
                number = "+1 555-0133",
                name = "Alex Rivera",
                sizeBytes = 3_480_000L,
                lastModified = nowMs - day - 4 * hour,
            ),
            Recording(
                id = -5L,
                uri = "content://demo/call_5",
                fileName = "2026-11-30_09-30-00_Courier_Support.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - 4 * day,
                durationMs = 192_000L, // 3:12
                direction = Direction.INCOMING,
                number = "+1 555-0185",
                name = "Courier Dispatch",
                sizeBytes = 772_000L,
                lastModified = nowMs - 4 * day,
            ),
            Recording(
                id = -6L,
                uri = "content://demo/call_6",
                fileName = "2026-11-30_08-12-00_CallRecording.ogg",
                mimeType = "audio/ogg",
                startedAt = nowMs - 4 * day - 2 * hour,
                durationMs = 115_000L, // 1:55
                direction = Direction.UNKNOWN,
                number = null,
                name = null,
                sizeBytes = 460_000L,
                lastModified = nowMs - 4 * day - 2 * hour,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UiStylePickerSheet(
    config: UiStyleConfig,
    onUpdate: ((UiStyleConfig) -> UiStyleConfig) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tune),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "UI Style Playground",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Try every option live, then copy your picks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Preview helper card (data + light/dark)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "PREVIEW HELPERS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OptionChipGroup(
                        title = "Data state",
                        options = PreviewDataMode.entries,
                        selected = config.previewData,
                        labelOf = { it.label },
                        onSelect = { mode -> onUpdate { it.copy(previewData = mode) } },
                    )
                    OptionChipGroup(
                        title = "Light / Dark preview",
                        options = AppearanceMode.entries,
                        selected = config.appearanceOverride,
                        labelOf = { it.label },
                        onSelect = { mode -> onUpdate { it.copy(appearanceOverride = mode) } },
                    )
                }
            }

            // 1. Theme
            PickerSection(title = "1. Color Theme") {
                OptionChipGroup(
                    options = ThemeOption.entries,
                    selected = config.themeOption,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(themeOption = opt) } },
                )
            }

            // 2. Recordings List Style + Avatar
            PickerSection(title = "2. Recordings List & Avatars") {
                OptionChipGroup(
                    options = ListStyleOption.entries,
                    selected = config.listStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(listStyle = opt) } },
                )
                Spacer(Modifier.height(6.dp))
                OptionChipGroup(
                    title = "Avatar style",
                    options = AvatarStyleOption.entries,
                    selected = config.avatarStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(avatarStyle = opt) } },
                )
            }

            // 3. Top Bar & Filter Chips
            PickerSection(title = "3. Top Bar, Search & Filter Chips") {
                OptionChipGroup(
                    options = TopBarStyleOption.entries,
                    selected = config.topBarStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(topBarStyle = opt) } },
                )
                Spacer(Modifier.height(6.dp))
                OptionChipGroup(
                    title = "Direction filter chips",
                    options = listOf(true, false),
                    selected = config.showFilterChips,
                    labelOf = { if (it) "Show filter chips" else "Hide filter chips" },
                    onSelect = { show -> onUpdate { it.copy(showFilterChips = show) } },
                )
            }

            // 4. Audio Playback
            PickerSection(title = "4. Audio Playback Experience") {
                OptionChipGroup(
                    options = PlaybackStyleOption.entries,
                    selected = config.playbackStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(playbackStyle = opt) } },
                )
            }

            // 5. Actions & Delete
            PickerSection(title = "5. Actions & Delete Confirmation") {
                OptionChipGroup(
                    options = ActionsDeleteOption.entries,
                    selected = config.actionsDeleteStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(actionsDeleteStyle = opt) } },
                )
            }

            // 6. Setup & Empty States
            PickerSection(title = "6. First-Run Setup & Empty States") {
                OptionChipGroup(
                    options = SetupEmptyOption.entries,
                    selected = config.setupEmptyStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(setupEmptyStyle = opt) } },
                )
            }

            // 7. Settings & Diagnostics
            PickerSection(title = "7. Settings & Diagnostics Layout") {
                OptionChipGroup(
                    options = SettingsStyleOption.entries,
                    selected = config.settingsStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(settingsStyle = opt) } },
                )
            }

            // 8. Motion
            PickerSection(title = "8. Motion & Micro-Interactions") {
                OptionChipGroup(
                    options = MotionStyleOption.entries,
                    selected = config.motionStyle,
                    labelOf = { it.label },
                    onSelect = { opt -> onUpdate { it.copy(motionStyle = opt) } },
                )
            }

            // Current summary box
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "CURRENT SELECTION",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = config.selectionSummary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onReset) {
                    Text("Reset")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text("Done")
                    }
                    FilledTonalButton(onClick = {
                        val summary = config.selectionSummary()
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Recall UI selection", summary))
                        Toast.makeText(context, "Selection copied!", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Copy picks")
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> OptionChipGroup(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    title: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(option) },
                    label = {
                        Text(
                            text = labelOf(option),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
    }
}
