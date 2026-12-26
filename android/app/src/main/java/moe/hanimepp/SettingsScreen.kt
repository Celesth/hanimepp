package moe.hanimepp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.PillSegmentedControl
import moe.hanimepp.ui.components.floatingBottomBarClearance

@Composable
fun SettingsScreen(
    preferredQualityIndex: Int,
    onPreferredQualityChanged: (Int) -> Unit,
) {
    val selectedQuality = preferredQualityIndex.coerceIn(0, qualityOptions.lastIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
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
        GroupedCard {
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
        IosSectionHeader("About")
        Spacer(Modifier.height(8.dp))
        GroupedCard {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "hanimepp ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Built from the shared C++ core with a native Android interface and Media3 playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Requests are rate limited to one at a time, retried with backoff, and capped at 8 MiB.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
