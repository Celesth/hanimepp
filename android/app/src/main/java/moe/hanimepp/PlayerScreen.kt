@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package moe.hanimepp

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.net.Uri
import android.util.TypedValue
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.PillSegmentedControl

@Composable
fun PlayerScreen(
    request: PlaybackRequest,
    initialQualityIndex: Int,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onAddClip: (Long, Long) -> Unit,
    subtitleSettings: SubtitleSettings,
    onSubtitleSettingsChanged: (SubtitleSettings) -> Unit,
    onQualityChanged: (Int) -> Unit,
    onProgress: (Long, Long) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    // Immersive fullscreen playback: hide the system bars and switch to
    // landscape while this screen is active, then restore everything on exit.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val window = activity?.window
        val previousOrientation = activity?.requestedOrientation
        if (activity != null && window != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
            if (activity != null && previousOrientation != null) {
                activity.requestedOrientation = previousOrientation
            }
        }
    }

    var state by remember(request.episode.url) {
        mutableStateOf<LoadState<VideoStream>>(LoadState.Loading)
    }
    var reloadToken by remember(request.episode.url) { mutableIntStateOf(0) }

    LaunchedEffect(request.episode.url, reloadToken) {
        state = LoadState.Loading
        state = try {
            LoadState.Success(NativeApi.resolveStream(request.episode.url))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not resolve the video stream.")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (val current = state) {
            LoadState.Loading -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Resolving stream…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }

            is LoadState.Error -> Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Playback unavailable",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Spacer(Modifier.height(14.dp))
                IosButton(
                    text = "Try again",
                    onClick = { reloadToken++ },
                    style = IosButtonStyle.Tonal,
                    height = 40.dp,
                )
            }

            is LoadState.Success -> PlayerContent(
                request = request,
                stream = current.value,
                initialQualityIndex = initialQualityIndex,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onAddClip = onAddClip,
                subtitleSettings = subtitleSettings,
                onSubtitleSettingsChanged = onSubtitleSettingsChanged,
                onQualityChanged = onQualityChanged,
                onProgress = onProgress,
                onBack = onBack,
            )
        }

        if (state !is LoadState.Success) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp),
            ) {
                IosButton(
                    text = "Back",
                    onClick = onBack,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    style = IosButtonStyle.Tonal,
                    height = 40.dp,
                )
            }
        }
    }
}

@Composable
private fun PlayerContent(
    request: PlaybackRequest,
    stream: VideoStream,
    initialQualityIndex: Int,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onAddClip: (Long, Long) -> Unit,
    subtitleSettings: SubtitleSettings,
    onSubtitleSettingsChanged: (SubtitleSettings) -> Unit,
    onQualityChanged: (Int) -> Unit,
    onProgress: (Long, Long) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var qualityIndex by remember(stream) {
        mutableIntStateOf(initialQualityIndex.coerceIn(0, qualityOptions.lastIndex))
    }
    var subtitleIndex by remember(stream) {
        mutableIntStateOf(defaultSubtitleIndex(stream.subtitles))
    }
    var playerError by remember { mutableStateOf<String?>(null) }
    var currentTracks by remember { mutableStateOf<Tracks?>(null) }
    var tracksRevision by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember {
        mutableLongStateOf(request.startPositionMs.coerceAtLeast(0L))
    }
    var durationMs by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsToken by remember { mutableIntStateOf(0) }
    var showMenu by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableStateOf<Float?>(null) }
    var clipNotice by remember { mutableStateOf<String?>(null) }
    var skipNotice by remember { mutableStateOf<String?>(null) }
    val currentOnProgress by rememberUpdatedState(onProgress)
    val currentShowMenu by rememberUpdatedState(showMenu)

    val exoPlayer = remember(stream) {
        val requestHeaders: Map<String, String> = NativeBridge.requestHeaders(
            if (stream.embedUrl.isNotBlank()) {
                mapOf("Referer" to stream.embedUrl)
            } else {
                emptyMap()
            }
        )
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(NativeBridge.userAgent)
            .setConnectTimeoutMs(5_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(requestHeaders)
        val mediaSourceFactory = DefaultMediaSourceFactory(httpDataSourceFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
                tracksRevision++
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.message ?: "Playback error"
                controlsVisible = true
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val duration = exoPlayer.duration
            currentOnProgress(
                exoPlayer.currentPosition.coerceAtLeast(0L),
                if (duration > 0L) duration else 0L,
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        var ticks = 0
        while (isActive) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val duration = exoPlayer.duration
            if (duration > 0L) {
                durationMs = duration
            }
            ticks++
            if (ticks >= 4) {
                ticks = 0
                if (duration > 0L) {
                    currentOnProgress(positionMs, duration)
                }
            }
            delay(500L)
        }
    }

    val selection = remember(stream, qualityIndex) {
        selectStreamUrl(stream, qualityOptions[qualityIndex].height)
    }

    LaunchedEffect(exoPlayer, selection.url) {
        playerError = null
        val firstMedia = exoPlayer.currentMediaItem == null
        val position = if (firstMedia) {
            request.startPositionMs.coerceAtLeast(0L)
        } else {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        }
        exoPlayer.setMediaItem(buildMediaItem(stream, selection.url), position)
        if (firstMedia) {
            exoPlayer.playWhenReady = true
        }
        exoPlayer.prepare()
    }

    LaunchedEffect(exoPlayer, selection.url, tracksRevision, subtitleIndex, stream) {
        applySubtitleSelection(exoPlayer, currentTracks, stream, subtitleIndex)
    }

    LaunchedEffect(controlsVisible, controlsToken, isPlaying, showMenu) {
        if (controlsVisible && isPlaying && !showMenu) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(clipNotice) {
        if (clipNotice != null) {
            delay(2_500L)
            clipNotice = null
        }
    }

    LaunchedEffect(skipNotice) {
        if (skipNotice != null) {
            delay(750L)
            skipNotice = null
        }
    }

    val bumpControls: () -> Unit = {
        controlsVisible = true
        controlsToken++
    }

    BackHandler(enabled = showMenu) {
        showMenu = false
        controlsToken++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.player = exoPlayer
                applySubtitleAppearance(view, subtitleSettings)
            },
            onRelease = { view ->
                view.player = null
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Single tap toggles overlay controls; double tap on the left/right
        // side seeks backward/forward by five seconds.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(exoPlayer) {
                    detectTapGestures(
                        onTap = {
                            if (currentShowMenu) {
                                showMenu = false
                                controlsVisible = true
                            } else {
                                controlsVisible = !controlsVisible
                            }
                            controlsToken++
                        },
                        onDoubleTap = { offset ->
                            val step = 5_000L
                            val duration = exoPlayer.duration
                            if (offset.x < size.width / 2f) {
                                val target = (exoPlayer.currentPosition - step).coerceAtLeast(0L)
                                exoPlayer.seekTo(target)
                                positionMs = target
                                skipNotice = "-5s"
                            } else {
                                val current = exoPlayer.currentPosition.coerceAtLeast(0L)
                                val target = if (duration > 0L) {
                                    (current + step).coerceAtMost(duration)
                                } else {
                                    current + step
                                }
                                exoPlayer.seekTo(target)
                                positionMs = target
                                skipNotice = "+5s"
                            }
                            controlsVisible = true
                            controlsToken++
                        },
                    )
                },
        )

        skipNotice?.let { notice ->
            Box(
                modifier = Modifier
                    .align(
                        if (notice.startsWith("-")) Alignment.CenterStart
                        else Alignment.CenterEnd
                    )
                    .padding(horizontal = 36.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Transparent,
                                )
                            )
                        )
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 18.dp)
                        .padding(top = 12.dp, bottom = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IosButton(
                        text = "Back",
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        style = IosButtonStyle.Tonal,
                        height = 38.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = episodeTitle(request.episode, 0),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            val clipMs = request.clipPositionMs
                            if (clipMs != null) {
                                Spacer(Modifier.width(8.dp))
                                TimestampCapsule(
                                    timestampMs = clipMs,
                                    container = Color.White.copy(alpha = 0.16f),
                                    content = Color.White,
                                )
                            }
                        }
                        if (request.series.title.isNotBlank()) {
                            Text(
                                text = request.series.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.70f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PlayerGlyphButton(
                        contentDescription = if (isFavorite) {
                            "Remove from Your library"
                        } else {
                            "Add to Your library"
                        },
                        onClick = {
                            onToggleFavorite()
                            bumpControls()
                        },
                    ) {
                        BookmarkGlyph(
                            filled = isFavorite,
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PlayerGlyphButton(
                        contentDescription = "Share episode",
                        onClick = {
                            ShareUtils.shareEpisode(
                                context = context,
                                title = episodeTitle(request.episode, 0),
                                url = request.episode.url,
                            )
                            bumpControls()
                        },
                    ) {
                        ShareGlyph(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PlayerIconButton(
                        icon = Icons.Filled.Settings,
                        contentDescription = "Playback settings",
                        onClick = {
                            showMenu = !showMenu
                            bumpControls()
                        },
                    )
                }

                // Center play / pause or buffering indicator.
                Box(
                    modifier = Modifier.align(Alignment.Center),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(54.dp),
                            strokeWidth = 3.dp,
                            color = Color.White,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (isPlaying) {
                                        exoPlayer.pause()
                                    } else {
                                        exoPlayer.play()
                                    }
                                    bumpControls()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isPlaying) {
                                PauseGlyph()
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                        }
                    }
                }

                // Bottom seek bar + quality/subtitle shortcuts.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.86f),
                                )
                            )
                        )
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 20.dp)
                        .padding(top = 34.dp, bottom = 12.dp),
                ) {
                    val maxDuration = durationMs.coerceAtLeast(1L).toFloat()
                    val sliderValue = (scrubPosition ?: positionMs.toFloat())
                        .coerceIn(0f, maxDuration)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatTime(scrubPosition?.toLong() ?: positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                        Text(
                            text = " / ${formatTime(durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f),
                        )
                    }
                    Slider(
                        value = sliderValue,
                        onValueChange = { value ->
                            scrubPosition = value
                            controlsVisible = true
                            controlsToken++
                        },
                        onValueChangeFinished = {
                            val target = scrubPosition
                            if (target != null) {
                                val targetMs = target.toLong().coerceAtLeast(0L)
                                exoPlayer.seekTo(targetMs)
                                positionMs = targetMs
                            }
                            scrubPosition = null
                            controlsToken++
                        },
                        valueRange = 0f..maxDuration,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.30f),
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ControlChip(
                            label = "Quality: ${qualityOptions[qualityIndex].label}",
                            onClick = {
                                showMenu = true
                                bumpControls()
                            },
                        )
                        if (stream.subtitles.isNotEmpty()) {
                            ControlChip(
                                label = if (subtitleIndex < 0) {
                                    "Subtitles: Off"
                                } else {
                                    "CC: ${subtitleName(stream.subtitles[subtitleIndex], subtitleIndex)}"
                                },
                                onClick = {
                                    showMenu = true
                                    bumpControls()
                                },
                            )
                        }
                        PlayerActionChip(
                            text = clipNotice ?: "Clip ${formatTime(positionMs)}",
                            onClick = {
                                onAddClip(positionMs, durationMs)
                                clipNotice = "Saved clip at ${formatTime(positionMs)}"
                                bumpControls()
                            },
                        ) {
                            ClockGlyph(
                                modifier = Modifier.size(13.dp),
                                color = Color.White,
                            )
                        }
                        ControlChip(
                            label = "Menu",
                            onClick = {
                                showMenu = true
                                bumpControls()
                            },
                        )
                    }
                }
            }
        }

        // Playback menu overlay (quality + subtitles), shown over the video.
        AnimatedVisibility(
            visible = showMenu,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it / 2 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it / 2 }),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(340.dp)
                    .background(Color(0xF2121214))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Playback",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    PlayerIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = "Close playback menu",
                        onClick = {
                            showMenu = false
                            controlsToken++
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))
                IosSectionHeader("Quality")
                Spacer(Modifier.height(8.dp))
                PillSegmentedControl(
                    options = qualityOptions.map { it.label },
                    selectedIndex = qualityIndex,
                    onSelect = { index ->
                        qualityIndex = index
                        onQualityChanged(index)
                        controlsToken++
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = qualitySummary(stream, qualityOptions[qualityIndex], selection),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (stream.subtitles.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    IosSectionHeader("Subtitles")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChoiceChip(
                            label = "Off",
                            selected = subtitleIndex < 0,
                            onClick = {
                                subtitleIndex = -1
                                controlsToken++
                            },
                        )
                        stream.subtitles.forEachIndexed { index, track ->
                            ChoiceChip(
                                label = subtitleName(track, index),
                                selected = subtitleIndex == index,
                                onClick = {
                                    subtitleIndex = index
                                    controlsToken++
                                },
                            )
                        }
                    }
                }

                if (stream.subtitles.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Subtitle size",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${subtitleSettings.textSizeSp.roundToInt()} sp",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                    Slider(
                        value = subtitleSettings.textSizeSp.coerceIn(12f, 44f),
                        onValueChange = {
                            onSubtitleSettingsChanged(subtitleSettings.copy(textSizeSp = it))
                        },
                        valueRange = 12f..44f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.30f),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Subtitle background",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(subtitleSettings.backgroundOpacity.coerceIn(0f, 1f) * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                    Slider(
                        value = subtitleSettings.backgroundOpacity.coerceIn(0f, 1f),
                        onValueChange = {
                            onSubtitleSettingsChanged(subtitleSettings.copy(backgroundOpacity = it))
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.30f),
                        ),
                    )
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "Quality changes restart the stream at the current position. Double-tap the left or right side of the video to skip 5 seconds. Subtitles are downloaded from hanime.moe.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        playerError?.let { message ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.80f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Playback failed",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    IosButton(
                        text = "Retry",
                        onClick = {
                            playerError = null
                            exoPlayer.prepare()
                            bumpControls()
                        },
                        style = IosButtonStyle.Tonal,
                        height = 38.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun PlayerGlyphButton(
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun PlayerActionChip(
    text: String,
    onClick: () -> Unit,
    content: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.15f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (content != null) {
            content()
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ControlChip(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.15f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PauseGlyph() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White),
        )
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class SelectedStream(
    val url: String,
    val sourceHeight: Int?,
)

private fun selectStreamUrl(stream: VideoStream, targetHeight: Int): SelectedStream {
    if (targetHeight <= 0 || stream.variants.isEmpty()) {
        return SelectedStream(stream.streamUrl, null)
    }

    val exact = stream.variants
        .filter { it.height == targetHeight }
        .maxByOrNull { it.bandwidth }
    if (exact != null) {
        return SelectedStream(exact.url, exact.height)
    }

    // No exact server variant (e.g. 420p): pick the smallest larger variant so
    // the player scales it down to the requested output height.
    val nextLarger = stream.variants
        .filter { it.height > targetHeight }
        .minWithOrNull(compareBy<VideoVariant> { it.height }.thenByDescending { it.bandwidth })
    if (nextLarger != null) {
        return SelectedStream(nextLarger.url, nextLarger.height)
    }

    val bestAvailable = stream.variants
        .maxWithOrNull(compareBy<VideoVariant> { it.height }.thenBy { it.bandwidth })
    return if (bestAvailable != null) {
        SelectedStream(bestAvailable.url, bestAvailable.height)
    } else {
        SelectedStream(stream.streamUrl, null)
    }
}

private fun qualitySummary(
    stream: VideoStream,
    option: QualityOption,
    selection: SelectedStream,
): String {
    if (stream.variants.isEmpty()) {
        return if (option.height == 0) {
            "Adaptive stream"
        } else {
            "Requested ${option.label} · server variants unavailable, playing the source stream"
        }
    }
    val variants = stream.variants.map { it.resolution }.distinct().joinToString(" ")
    if (option.height == 0) {
        return "Adaptive stream · server variants: $variants"
    }
    val sourceHeight = selection.sourceHeight
    return when {
        sourceHeight == null -> "Playing the source stream"
        sourceHeight > option.height ->
            "${option.label} uses the ${sourceHeight}p stream scaled down · server variants: $variants"
        sourceHeight == option.height ->
            "${option.label} stream · server variants: $variants"
        else ->
            "Requested ${option.label}; best available is ${sourceHeight}p · server variants: $variants"
    }
}

private fun applySubtitleAppearance(view: PlayerView, settings: SubtitleSettings) {
    val subtitleView = view.subtitleView ?: return
    val edgeType = when (settings.edgeStyle) {
        SubtitleEdgeStyle.Outline -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleEdgeStyle.Shadow -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        SubtitleEdgeStyle.None -> CaptionStyleCompat.EDGE_TYPE_NONE
    }
    val style = CaptionStyleCompat(
        settings.textColor,
        settings.backgroundColor,
        android.graphics.Color.TRANSPARENT,
        edgeType,
        android.graphics.Color.BLACK,
        Typeface.DEFAULT_BOLD,
    )
    subtitleView.setApplyEmbeddedStyles(false)
    subtitleView.setApplyEmbeddedFontSizes(false)
    subtitleView.setStyle(style)
    subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, settings.textSizeSp)
    subtitleView.setBottomPaddingFraction(settings.bottomPaddingFraction)
}

private fun defaultSubtitleIndex(subtitles: List<SubtitleTrack>): Int {
    if (subtitles.isEmpty()) {
        return -1
    }
    val explicit = subtitles.indexOfFirst { it.isDefault }
    return if (explicit >= 0) explicit else 0
}

private fun subtitleId(index: Int): String = "hanimepp-sub-$index"

private fun subtitleMimeType(url: String): String {
    val path = Uri.parse(url).path?.lowercase().orEmpty()
    return when (path.substringAfterLast('.', "")) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        else -> MimeTypes.TEXT_VTT
    }
}

private fun buildMediaItem(stream: VideoStream, streamUrl: String): MediaItem {
    val defaultIndex = defaultSubtitleIndex(stream.subtitles)
    val subtitleConfigurations = stream.subtitles.mapIndexedNotNull { index, track ->
        if (track.url.isBlank()) {
            return@mapIndexedNotNull null
        }
        val builder = MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
            .setMimeType(subtitleMimeType(track.url))
            .setId(subtitleId(index))
            .setLabel(subtitleName(track, index))
        if (track.language.isNotBlank()) {
            builder.setLanguage(track.language)
        }
        if (index == defaultIndex) {
            builder.setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        }
        builder.build()
    }

    val builder = MediaItem.Builder()
        .setUri(streamUrl)
        .setSubtitleConfigurations(subtitleConfigurations)
    if (stream.pageUrl.isNotBlank()) {
        builder.setMediaId(stream.pageUrl)
    }
    return builder.build()
}

private fun applySubtitleSelection(
    player: ExoPlayer,
    tracks: Tracks?,
    stream: VideoStream,
    selectedIndex: Int,
) {
    if (stream.subtitles.isEmpty()) {
        return
    }

    val parameters = player.trackSelectionParameters.buildUpon()
    parameters.clearOverridesOfType(C.TRACK_TYPE_TEXT)

    if (selectedIndex < 0) {
        parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    } else {
        parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        val target = stream.subtitles.getOrNull(selectedIndex)
        val id = subtitleId(selectedIndex)
        var matchedGroup: Tracks.Group? = null
        var matchedTrackIndex = 0

        if (tracks != null && target != null) {
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) {
                    continue
                }
                for (trackIndex in 0 until group.length) {
                    val format = group.getTrackFormat(trackIndex)
                    val idMatches = format.id == id
                    val languageMatches = target.language.isNotBlank() &&
                        format.language?.equals(target.language, ignoreCase = true) == true
                    val labelMatches = target.label.isBlank() ||
                        format.label?.equals(target.label, ignoreCase = true) == true
                    if (idMatches || (languageMatches && labelMatches)) {
                        matchedGroup = group
                        matchedTrackIndex = trackIndex
                        break
                    }
                }
                if (matchedGroup != null) {
                    break
                }
            }
        }

        val group = matchedGroup
        if (group != null) {
            parameters.setOverrideForType(
                TrackSelectionOverride(group.mediaTrackGroup, matchedTrackIndex)
            )
        } else {
            parameters.setPreferredTextLanguage(
                target?.language?.takeIf { it.isNotBlank() }
            )
        }
    }

    val desired = parameters.build()
    if (desired != player.trackSelectionParameters) {
        player.trackSelectionParameters = desired
    }
}
