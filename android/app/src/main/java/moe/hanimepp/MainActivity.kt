package moe.hanimepp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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

private sealed interface AppDestination {
    data class Tabs(val tab: String) : AppDestination
    data class Series(val card: MediaCard) : AppDestination
    data class Player(val request: PlaybackRequest) : AppDestination
}

@Composable
fun HanimeppApp() {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("hanimepp_preferences", Context.MODE_PRIVATE)
    }
    val historyStore = remember { WatchHistoryStore(context) }
    var preferredQuality by rememberSaveable {
        mutableIntStateOf(preferences.getInt("quality_index", 0))
    }
    var currentTab by rememberSaveable { mutableStateOf("videos") }
    var selectedSeries by remember { mutableStateOf<MediaCard?>(null) }
    var playbackRequest by remember { mutableStateOf<PlaybackRequest?>(null) }
    var history by remember { mutableStateOf(historyStore.load()) }
    val hazeState = rememberHazeState()

    val refreshHistory = {
        history = historyStore.load()
    }

    val startPlayback: (PlaybackRequest) -> Unit = { request ->
        historyStore.touch(request)
        refreshHistory()
        playbackRequest = request
    }

    BackHandler(enabled = playbackRequest != null) {
        playbackRequest = null
        refreshHistory()
    }
    BackHandler(enabled = playbackRequest == null && selectedSeries != null) {
        selectedSeries = null
    }

    val destination = when {
        playbackRequest != null -> AppDestination.Player(playbackRequest!!)
        selectedSeries != null -> AppDestination.Series(selectedSeries!!)
        else -> AppDestination.Tabs(currentTab)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Zoom between the tabs, series detail and the fullscreen player so
        // opening a card feels like it expands into the next screen.
        AnimatedContent(
            targetState = destination,
            transitionSpec = {
                val enteringPlayer = targetState is AppDestination.Player
                val leavingPlayer = initialState is AppDestination.Player
                val enterScale = when {
                    enteringPlayer -> 0.93f
                    leavingPlayer -> 1.05f
                    else -> 0.96f
                }
                val exitScale = when {
                    enteringPlayer -> 1.04f
                    leavingPlayer -> 0.94f
                    else -> 0.96f
                }
                (
                    fadeIn(
                        animationSpec = tween(
                            durationMillis = 260,
                            easing = FastOutSlowInEasing,
                        )
                    ) + scaleIn(
                        initialScale = enterScale,
                        animationSpec = tween(
                            durationMillis = 320,
                            easing = FastOutSlowInEasing,
                        )
                    )
                ).togetherWith(
                    fadeOut(animationSpec = tween(durationMillis = 200)) +
                        scaleOut(
                            targetScale = exitScale,
                            animationSpec = tween(
                                durationMillis = 260,
                                easing = FastOutSlowInEasing,
                            )
                        )
                )
            },
            label = "screenZoom",
            modifier = Modifier.fillMaxSize(),
        ) { target ->
            when (target) {
                is AppDestination.Player -> {
                    val request = target.request
                    PlayerScreen(
                        request = request,
                        initialQualityIndex = preferredQuality,
                        onQualityChanged = { index ->
                            preferredQuality = index
                            preferences.edit().putInt("quality_index", index).apply()
                        },
                        onProgress = { positionMs, durationMs ->
                            historyStore.updateProgress(request, positionMs, durationMs)
                        },
                        onBack = {
                            playbackRequest = null
                            refreshHistory()
                        },
                    )
                }

                is AppDestination.Series -> {
                    val series = target.card
                    SeriesDetailScreen(
                        seriesUrl = series.url,
                        onBack = { selectedSeries = null },
                        onPlay = { detail, episode ->
                            startPlayback(PlaybackRequest(detail, episode))
                        },
                    )
                }

                is AppDestination.Tabs -> {
                    val tab = target.tab
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(hazeState),
                        ) {
                            when (tab) {
                                "search" -> SearchScreen(
                                    onMediaClick = { card ->
                                        startPlayback(card.toPlaybackRequest())
                                    },
                                )

                                "settings" -> SettingsScreen(
                                    preferredQualityIndex = preferredQuality,
                                    onPreferredQualityChanged = { index ->
                                        preferredQuality = index
                                        preferences.edit().putInt("quality_index", index).apply()
                                    },
                                )

                                else -> VideosScreen(
                                    history = history,
                                    onContinueWatching = { entry ->
                                        startPlayback(entry.toPlaybackRequest())
                                    },
                                    onSeriesClick = { card -> selectedSeries = card },
                                    onPlayVideo = { card ->
                                        startPlayback(card.toPlaybackRequest())
                                    },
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
                                    route = "search",
                                    title = "Search",
                                    selectedIcon = Icons.Filled.Search,
                                    unselectedIcon = Icons.Filled.Search,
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
                            currentRoute = tab,
                            onSelect = { item -> currentTab = item.route },
                            hazeState = hazeState,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}
