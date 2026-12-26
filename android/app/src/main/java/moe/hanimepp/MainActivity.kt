package moe.hanimepp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import moe.hanimepp.ui.components.FloatingPillBottomBar
import moe.hanimepp.ui.components.PillNavItem

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HanimeppTheme {
                HanimeppApp()
            }
        }
    }
}

data class PlaybackRequest(
    val series: SeriesDetail,
    val episode: Episode,
)

@Composable
fun HanimeppApp() {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("hanimepp_preferences", Context.MODE_PRIVATE)
    }
    var preferredQuality by rememberSaveable {
        mutableIntStateOf(preferences.getInt("quality_index", 0))
    }
    var currentTab by rememberSaveable { mutableStateOf("videos") }
    var selectedSeries by remember { mutableStateOf<SeriesCard?>(null) }
    var playbackRequest by remember { mutableStateOf<PlaybackRequest?>(null) }
    val hazeState = rememberHazeState()

    BackHandler(enabled = playbackRequest != null) {
        playbackRequest = null
    }
    BackHandler(enabled = playbackRequest == null && selectedSeries != null) {
        selectedSeries = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val playback = playbackRequest
        val series = selectedSeries
        when {
            playback != null -> {
                PlayerScreen(
                    request = playback,
                    initialQualityIndex = preferredQuality,
                    onQualityChanged = { index ->
                        preferredQuality = index
                        preferences.edit().putInt("quality_index", index).apply()
                    },
                    onBack = { playbackRequest = null },
                )
            }

            series != null -> {
                SeriesDetailScreen(
                    seriesUrl = series.url,
                    onBack = { selectedSeries = null },
                    onPlay = { detail, episode ->
                        playbackRequest = PlaybackRequest(detail, episode)
                    },
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(hazeState),
                ) {
                    when (currentTab) {
                        "settings" -> SettingsScreen(
                            preferredQualityIndex = preferredQuality,
                            onPreferredQualityChanged = { index ->
                                preferredQuality = index
                                preferences.edit().putInt("quality_index", index).apply()
                            },
                        )

                        else -> VideosScreen(
                            onSeriesClick = { card -> selectedSeries = card },
                        )
                    }
                }

                val items = remember {
                    listOf(
                        PillNavItem(
                            route = "videos",
                            title = "Videos",
                            selectedIcon = Icons.Filled.PlayArrow,
                            unselectedIcon = Icons.Filled.PlayArrow,
                        ),
                        PillNavItem(
                            route = "settings",
                            title = "Settings",
                            selectedIcon = Icons.Filled.Settings,
                            unselectedIcon = Icons.Filled.Settings,
                        ),
                    )
                }
                FloatingPillBottomBar(
                    items = items,
                    currentRoute = currentTab,
                    onSelect = { item -> currentTab = item.route },
                    hazeState = hazeState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
