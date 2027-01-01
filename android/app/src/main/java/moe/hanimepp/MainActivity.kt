package moe.hanimepp

import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import moe.hanimepp.ui.components.FloatingPillBottomBar
import moe.hanimepp.ui.components.PillNavItem

class MainActivity : ComponentActivity() {
    private var pendingLink by mutableStateOf<MediaCard?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingLink = ShareUtils.parseIncomingLink(intent?.data)
        ReleaseScheduler.rescheduleAll(this)
        setContent {
            HanimeppTheme {
                HanimeppApp(
                    incomingLink = pendingLink,
                    onIncomingLinkHandled = { pendingLink = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingLink = ShareUtils.parseIncomingLink(intent.data)
    }

    override fun onResume() {
        super.onResume()
        ReleaseScheduler.checkDue(this)
    }
}

private sealed interface AppDestination {
    data class Tabs(val tab: String) : AppDestination
    data class Series(val card: MediaCard) : AppDestination
    data class Browse(val initialTag: String) : AppDestination
    data class Player(val request: PlaybackRequest) : AppDestination
}

private data class BrowseRequest(val initialTag: String)

private fun sameUrl(a: String, b: String): Boolean = a.trimEnd('/') == b.trimEnd('/')

@Composable
fun HanimeppApp(
    incomingLink: MediaCard? = null,
    onIncomingLinkHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val preferences = remember {
        context.getSharedPreferences("hanimepp_preferences", Context.MODE_PRIVATE)
    }
    val historyStore = remember { WatchHistoryStore(context) }
    val libraryStore = remember { LibraryStore(context) }
    val upcomingStore = remember { UpcomingStore(context) }
    val subtitleStore = remember { SubtitleSettingsStore(context) }
    var preferredQuality by rememberSaveable {
        mutableIntStateOf(preferences.getInt("quality_index", 0))
    }
    var motionBlurStrength by rememberSaveable {
        mutableFloatStateOf(preferences.getFloat("motion_blur_strength", 0.55f))
    }
    var debugLogsEnabled by rememberSaveable {
        mutableStateOf(preferences.getBoolean("debug_logs", false))
    }
    var subtitleSettings by remember { mutableStateOf(subtitleStore.load()) }
    var currentTab by rememberSaveable { mutableStateOf("home") }
    var selectedSeries by remember { mutableStateOf<MediaCard?>(null) }
    var browseRequest by remember { mutableStateOf<BrowseRequest?>(null) }
    var playbackRequest by remember { mutableStateOf<PlaybackRequest?>(null) }
    var history by remember { mutableStateOf(historyStore.load()) }
    var favorites by remember { mutableStateOf(libraryStore.loadFavorites()) }
    var watched by remember { mutableStateOf(libraryStore.loadWatched()) }
    var clips by remember { mutableStateOf(libraryStore.loadClips()) }
    var upcomingReleases by remember { mutableStateOf(upcomingStore.load()) }

    val refreshHistory = {
        history = historyStore.load()
    }
    val refreshLibrary = {
        favorites = libraryStore.loadFavorites()
        watched = libraryStore.loadWatched()
        clips = libraryStore.loadClips()
    }

    LaunchedEffect(incomingLink) {
        if (incomingLink != null) {
            playbackRequest = null
            browseRequest = null
            selectedSeries = incomingLink
            onIncomingLinkHandled()
        }
    }

    val notifiedReleaseKeys = remember(upcomingReleases) {
        upcomingReleases.filter { it.notify }.map { it.key }.toSet()
    }

    val startPlayback: (PlaybackRequest) -> Unit = { request ->
        historyStore.touch(request)
        val episodeIndex = (request.episode.number.coerceAtLeast(1) - 1)
        libraryStore.markWatched(
            seriesUrl = request.series.url.ifBlank { request.episode.url },
            title = request.series.title.ifBlank { request.episode.title },
            posterUrl = request.series.coverUrl.ifBlank { request.episode.posterUrl },
            episodeTitle = episodeTitle(request.episode, episodeIndex),
        )
        refreshHistory()
        refreshLibrary()
        playbackRequest = request
    }

    val updateSubtitleSettings: (SubtitleSettings) -> Unit = { updated ->
        subtitleSettings = updated
        subtitleStore.save(updated)
    }

    BackHandler(enabled = playbackRequest != null) {
        playbackRequest = null
        refreshHistory()
    }
    BackHandler(enabled = playbackRequest == null && selectedSeries != null) {
        selectedSeries = null
    }
    BackHandler(enabled = playbackRequest == null && selectedSeries == null && browseRequest != null) {
        browseRequest = null
    }

    val destination = when {
        playbackRequest != null -> AppDestination.Player(playbackRequest!!)
        selectedSeries != null -> AppDestination.Series(selectedSeries!!)
        browseRequest != null -> AppDestination.Browse(browseRequest!!.initialTag)
        else -> AppDestination.Tabs(currentTab)
    }

    CompositionLocalProvider(LocalMotionBlurStrength provides motionBlurStrength) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            // Zoom between the tabs, details and the fullscreen player so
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
                            isFavorite = favorites.any {
                                sameUrl(it.seriesUrl, request.series.url)
                            },
                            onToggleFavorite = {
                                libraryStore.toggleFavorite(
                                    seriesUrl = request.series.url,
                                    title = request.series.title,
                                    posterUrl = request.series.coverUrl.ifBlank {
                                        request.episode.posterUrl
                                    },
                                )
                                refreshLibrary()
                            },
                            onAddClip = { positionMs, durationMs ->
                                val series = request.series
                                val episode = request.episode
                                val index = (episode.number.coerceAtLeast(1) - 1)
                                libraryStore.addClip(
                                    seriesUrl = series.url,
                                    seriesTitle = series.title,
                                    posterUrl = series.coverUrl.ifBlank { episode.posterUrl },
                                    episodeUrl = episode.url,
                                    episodeTitle = episodeTitle(episode, index),
                                    episodeNumber = episode.number.coerceAtLeast(1),
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                )
                                refreshLibrary()
                            },
                            subtitleSettings = subtitleSettings,
                            onSubtitleSettingsChanged = updateSubtitleSettings,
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
                        val card = target.card
                        SeriesDetailScreen(
                            seriesUrl = card.url,
                            isFavorite = { url ->
                                favorites.any { sameUrl(it.seriesUrl, url) }
                            },
                            onToggleFavorite = { detail ->
                                libraryStore.toggleFavorite(
                                    seriesUrl = detail.url,
                                    title = detail.title,
                                    posterUrl = detail.coverUrl,
                                )
                                refreshLibrary()
                            },
                            onBack = { selectedSeries = null },
                            onPlay = { detail, episode ->
                                startPlayback(PlaybackRequest(detail, episode))
                            },
                            onTagClick = { tagSlug ->
                                selectedSeries = null
                                browseRequest = BrowseRequest(tagSlug)
                            },
                        )
                    }

                    is AppDestination.Browse -> {
                        BrowseScreen(
                            initialTag = target.initialTag,
                            onBack = { browseRequest = null },
                            onMediaClick = { card -> selectedSeries = card },
                        )
                    }

                    is AppDestination.Tabs -> {
                        val tab = if (target.tab == "videos") "home" else target.tab
                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                when (tab) {
                                    "search" -> SearchScreen(
                                        onMediaClick = { card ->
                                            selectedSeries = card
                                        },
                                        onOpenBrowse = { tagSlug ->
                                            browseRequest = BrowseRequest(tagSlug.orEmpty())
                                        },
                                    )

                                    "library" -> LibraryScreen(
                                        favorites = favorites,
                                        history = history,
                                        watched = watched,
                                        clips = clips,
                                        onFavoriteClick = { favorite ->
                                            selectedSeries = favorite.toMediaCard()
                                        },
                                        onContinueWatching = { entry ->
                                            startPlayback(entry.toPlaybackRequest())
                                        },
                                        onWatchedClick = { entry ->
                                            selectedSeries = entry.toMediaCard()
                                        },
                                        onClipClick = { clip ->
                                            startPlayback(clip.toPlaybackRequest())
                                        },
                                        onRemoveClip = { clip ->
                                            libraryStore.removeClip(clip.id)
                                            refreshLibrary()
                                        },
                                        onRemoveFavorite = { favorite ->
                                            libraryStore.removeFavorite(favorite.seriesUrl)
                                            refreshLibrary()
                                        },
                                        onRemoveWatched = { entry ->
                                            libraryStore.removeWatched(entry.seriesUrl)
                                            refreshLibrary()
                                        },
                                    )

                                    "settings" -> SettingsScreen(
                                        preferredQualityIndex = preferredQuality,
                                        onPreferredQualityChanged = { index ->
                                            preferredQuality = index
                                            preferences.edit().putInt("quality_index", index).apply()
                                        },
                                        subtitleSettings = subtitleSettings,
                                        onSubtitleSettingsChanged = updateSubtitleSettings,
                                        motionBlurStrength = motionBlurStrength,
                                        onMotionBlurStrengthChanged = { strength ->
                                            motionBlurStrength = strength
                                            preferences.edit()
                                                .putFloat("motion_blur_strength", strength)
                                                .apply()
                                        },
                                        debugLogsEnabled = debugLogsEnabled,
                                        onDebugLogsEnabledChanged = { enabled ->
                                            debugLogsEnabled = enabled
                                            DebugLog.enabled = enabled
                                            preferences.edit()
                                                .putBoolean("debug_logs", enabled)
                                                .apply()
                                        },
                                    )

                                    else -> VideosScreen(
                                        history = history,
                                        notifiedReleaseKeys = notifiedReleaseKeys,
                                        onContinueWatching = { entry ->
                                            startPlayback(entry.toPlaybackRequest())
                                        },
                                        onSeriesClick = { card -> selectedSeries = card },
                                        onPlayVideo = { card ->
                                            startPlayback(card.toPlaybackRequest())
                                        },
                                        onToggleReleaseNotify = { card, enabled ->
                                            val updated = upcomingStore.setNotify(card, enabled)
                                            upcomingReleases = updated
                                            val release = updated.firstOrNull {
                                                it.key == card.upcomingKey()
                                            }
                                            if (enabled && release != null &&
                                                ReleaseScheduler.hasNotificationPermission(context)
                                            ) {
                                                ReleaseScheduler.schedule(context, release)
                                            } else {
                                                ReleaseScheduler.cancel(context, card.upcomingKey())
                                            }
                                        },
                                        onUpcomingLoaded = { cards ->
                                            val synced = upcomingStore.syncFromCards(cards)
                                            upcomingReleases = synced
                                            ReleaseScheduler.rescheduleAll(context, synced)
                                        },
                                    )
                                }
                            }

                            val items = remember {
                                listOf(
                                    PillNavItem(
                                        route = "home",
                                        title = "Home",
                                        selectedIcon = Icons.Filled.Home,
                                        unselectedIcon = Icons.Filled.Home,
                                    ),
                                    PillNavItem(
                                        route = "library",
                                        title = "Your library",
                                        selectedIcon = Icons.Filled.Favorite,
                                        unselectedIcon = Icons.Filled.Favorite,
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
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
        }
    }
}
