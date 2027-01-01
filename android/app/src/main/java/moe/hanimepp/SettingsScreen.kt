package moe.hanimepp

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.IosSwitch
import moe.hanimepp.ui.components.PillSegmentedControl
import moe.hanimepp.ui.components.bitChordTextFieldColors
import moe.hanimepp.ui.components.floatingBottomBarClearance
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    preferredQualityIndex: Int,
    onPreferredQualityChanged: (Int) -> Unit,
    subtitleSettings: SubtitleSettings,
    onSubtitleSettingsChanged: (SubtitleSettings) -> Unit,
    motionBlurStrength: Float,
    onMotionBlurStrengthChanged: (Float) -> Unit,
    debugLogsEnabled: Boolean,
    onDebugLogsEnabledChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val headersStore = remember { CustomHeadersStore(context) }
    val motionBlur = rememberScrollMotionBlurState()
    val selectedQuality = preferredQualityIndex.coerceIn(0, qualityOptions.lastIndex)

    var headersText by remember { mutableStateOf(headersStore.loadText()) }
    var headersStatus by remember { mutableStateOf<String?>(null) }
    var cacheStatus by remember { mutableStateOf<String?>(null) }
    var cacheBusy by remember { mutableStateOf(false) }
    var cookieStatus by remember { mutableStateOf<String?>(null) }
    var cookieBusy by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    val logRevision = DebugLog.version
    val logText = remember(logRevision) { DebugLog.snapshot() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .scrollMotionBlur(motionBlur)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp, bottom = floatingBottomBarClearance()),
    ) {
        IosLargeTitle(
            title = "Settings",
            subtitle = "hanimepp ${BuildConfig.VERSION_NAME}",
        )

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Playback")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "Preferred quality",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Applied when a video starts. You can still switch quality during playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                PillSegmentedControl(
                    options = qualityOptions.map { it.label },
                    selectedIndex = selectedQuality,
                    onSelect = onPreferredQualityChanged,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "420p plays the 480p stream scaled down. Auto adapts to the network.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Subtitles")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "Subtitle appearance",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Adjust size, color, background opacity, edge style and vertical position for subtitles during playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Text size",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${subtitleSettings.textSizeSp.roundToInt()} sp",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Slider(
                    value = subtitleSettings.textSizeSp.coerceIn(12f, 44f),
                    onValueChange = {
                        onSubtitleSettingsChanged(subtitleSettings.copy(textSizeSp = it))
                    },
                    valueRange = 12f..44f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onBackground,
                        activeTrackColor = MaterialTheme.colorScheme.onBackground,
                        inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.24f),
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Background opacity",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(subtitleSettings.backgroundOpacity.coerceIn(0f, 1f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Slider(
                    value = subtitleSettings.backgroundOpacity.coerceIn(0f, 1f),
                    onValueChange = {
                        onSubtitleSettingsChanged(subtitleSettings.copy(backgroundOpacity = it))
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onBackground,
                        activeTrackColor = MaterialTheme.colorScheme.onBackground,
                        inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.24f),
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Bottom position",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(subtitleSettings.bottomPaddingFraction.coerceIn(0f, 0.4f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Slider(
                    value = subtitleSettings.bottomPaddingFraction.coerceIn(0f, 0.4f),
                    onValueChange = {
                        onSubtitleSettingsChanged(subtitleSettings.copy(bottomPaddingFraction = it))
                    },
                    valueRange = 0f..0.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onBackground,
                        activeTrackColor = MaterialTheme.colorScheme.onBackground,
                        inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.24f),
                    ),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Text color",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    subtitleColorOptions.forEach { option ->
                        ChoiceChip(
                            label = option.label,
                            selected = subtitleSettings.textColor == option.color,
                            onClick = {
                                onSubtitleSettingsChanged(
                                    subtitleSettings.copy(textColor = option.color)
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Edge style",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SubtitleEdgeStyle.entries.forEach { style ->
                        ChoiceChip(
                            label = style.label,
                            selected = subtitleSettings.edgeStyle == style,
                            onClick = {
                                onSubtitleSettingsChanged(
                                    subtitleSettings.copy(edgeStyle = style)
                                )
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Motion & Animation")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Scroll motion blur",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Blur applied while scrolling. Cards still ease in with a cached reveal animation; the deck itself stays crisp.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "${(motionBlurStrength.coerceIn(0f, 1f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Slider(
                    value = motionBlurStrength.coerceIn(0f, 1f),
                    onValueChange = onMotionBlurStrengthChanged,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onBackground,
                        activeTrackColor = MaterialTheme.colorScheme.onBackground,
                        inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.24f),
                    ),
                )
                Text(
                    text = "Set to 0% to disable scroll blur.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Storage & Network")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "Cached pages, images and streams",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Clear cached JSON and image files so the next screen fetches fresh data.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IosButton(
                        text = if (cacheBusy) "Clearing…" else "Clear cache",
                        onClick = {
                            if (!cacheBusy) {
                                cacheBusy = true
                                cacheStatus = null
                                scope.launch {
                                    cacheStatus = try {
                                        val freed = NativeApi.clearCaches(context)
                                        "Cleared ${String.format(Locale.US, "%.1f", freed / (1024.0 * 1024.0))} MB of cache."
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        "Clear failed: ${error.message.orEmpty()}"
                                    }
                                    cacheBusy = false
                                }
                            }
                        },
                        style = IosButtonStyle.Tonal,
                        height = 40.dp,
                        enabled = !cacheBusy,
                    )
                    IosButton(
                        text = if (cookieBusy) "Fetching…" else "Fetch new cookies",
                        onClick = {
                            if (!cookieBusy) {
                                cookieBusy = true
                                cookieStatus = null
                                scope.launch {
                                    cookieStatus = try {
                                        val count = NativeApi.refreshCookies()
                                        "Fetched and stored $count fresh cookie(s) for hanime.moe."
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        "Cookie refresh failed: ${error.message.orEmpty()}"
                                    }
                                    cookieBusy = false
                                }
                            }
                        },
                        style = IosButtonStyle.Tonal,
                        height = 40.dp,
                        enabled = !cookieBusy,
                    )
                }
                cacheStatus?.let { status ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                cookieStatus?.let { status ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Custom Headers")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "Headers sent with requests",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "One header per line as Name: Value. Applies to page requests, images and playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = headersText,
                    onValueChange = {
                        headersText = it
                        headersStatus = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    textStyle = MaterialTheme.typography.bodySmall,
                    shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("X-Custom-Header: value") },
                    colors = bitChordTextFieldColors(),
                )
                Spacer(Modifier.height(10.dp))
                IosButton(
                    text = "Save custom headers",
                    onClick = {
                        headersStore.saveText(headersText)
                        val parsed = CustomHeadersStore.parse(headersText)
                        NativeBridge.setCustomHeaders(parsed)
                        headersStatus = if (parsed.isEmpty()) {
                            "Custom headers cleared."
                        } else {
                            "Saved ${parsed.size} custom header(s)."
                        }
                    },
                    style = IosButtonStyle.Tonal,
                    height = 40.dp,
                )
                headersStatus?.let { status ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("Debug")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Debug logs",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Capture network requests, cache hits, headers and cookie refreshes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    IosSwitch(
                        checked = debugLogsEnabled,
                        onCheckedChange = onDebugLogsEnabledChanged,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IosButton(
                        text = "Show debug logs",
                        onClick = { showLogs = true },
                        style = IosButtonStyle.Tonal,
                        height = 40.dp,
                    )
                    IosButton(
                        text = "Clear logs",
                        onClick = {
                            DebugLog.clear()
                        },
                        style = IosButtonStyle.Outline,
                        height = 40.dp,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        IosSectionHeader("About")
        Spacer(Modifier.height(8.dp))
        GroupedCard(modifier = Modifier.elementMotionBlur(motionBlur)) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.logo),
                        contentDescription = "hanimepp author icon",
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "hanimepp ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Created by Celesth · AI assistant: DeepSeek V4.1 Flash",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Built from the shared C++ core with a native Android interface and Media3 playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IosButton(
                        text = "GitHub repo",
                        onClick = { ShareUtils.openUrl(context, ShareUtils.REPO_URL) },
                        style = IosButtonStyle.Tonal,
                        height = 38.dp,
                        modifier = Modifier.weight(1f),
                    )
                    IosButton(
                        text = "Author",
                        onClick = { ShareUtils.openUrl(context, ShareUtils.AUTHOR_URL) },
                        style = IosButtonStyle.Outline,
                        height = 38.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Requests are rate limited to one at a time, retried with backoff, and capped at 8 MiB. Upcoming release dates are stored locally and reminders are checked against the device date without daily network requests.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showLogs) {
        AlertDialog(
            onDismissRequest = { showLogs = false },
            title = {
                Text(
                    text = "Debug logs",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = logText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogs = false }) {
                    Text("Close")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        DebugLog.clear()
                    }
                ) {
                    Text("Clear")
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}
