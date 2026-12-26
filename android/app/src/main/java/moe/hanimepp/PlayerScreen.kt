@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package moe.hanimepp

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.PillSegmentedControl

@Composable
fun PlayerScreen(
    request: PlaybackRequest,
    initialQualityIndex: Int,
    onQualityChanged: (Int) -> Unit,
    onBack: () -> Unit,
) {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IosButton(
                text = "Back",
                onClick = onBack,
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                style = IosButtonStyle.Tonal,
                height = 40.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = episodeTitle(request.episode, 0),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = request.series.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        when (val current = state) {
            LoadState.Loading -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Resolving stream…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            is LoadState.Error -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                MessageCard(
                    title = "Playback unavailable",
                    message = current.message,
                    actionText = "Try again",
                    onAction = { reloadToken++ },
                )
            }

            is LoadState.Success -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                PlayerContent(
                    stream = current.value,
                    initialQualityIndex = initialQualityIndex,
                    onQualityChanged = onQualityChanged,
                )
            }
        }
    }
}

@Composable
private fun PlayerContent(
    stream: VideoStream,
    initialQualityIndex: Int,
    onQualityChanged: (Int) -> Unit,
) {
    val context = LocalContext.current
    var qualityIndex by remember {
        mutableIntStateOf(initialQualityIndex.coerceIn(0, qualityOptions.lastIndex))
    }
    var subtitleIndex by remember(stream) {
        mutableIntStateOf(defaultSubtitleIndex(stream.subtitles))
    }
    var playerError by remember { mutableStateOf<String?>(null) }
    var currentTracks by remember { mutableStateOf<Tracks?>(null) }
    var tracksRevision by remember { mutableIntStateOf(0) }

    val exoPlayer = remember(stream) {
        val requestHeaders: Map<String, String> = if (stream.embedUrl.isNotBlank()) {
            mapOf("Referer" to stream.embedUrl)
        } else {
            emptyMap()
        }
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
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val selection = remember(stream, qualityIndex) {
        selectStreamUrl(stream, qualityOptions[qualityIndex].height)
    }

    LaunchedEffect(exoPlayer, selection.url) {
        playerError = null
        val firstMedia = exoPlayer.currentMediaItem == null
        val position = if (firstMedia) 0L else exoPlayer.currentPosition.coerceAtLeast(0L)
        exoPlayer.setMediaItem(buildMediaItem(stream, selection.url), position)
        if (firstMedia) {
            exoPlayer.playWhenReady = true
        }
        exoPlayer.prepare()
    }

    LaunchedEffect(exoPlayer, selection.url, tracksRevision, subtitleIndex, stream) {
        applySubtitleSelection(exoPlayer, currentTracks, stream, subtitleIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        setKeepContentOnPlayerReset(true)
                        keepScreenOn = true
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize(),
            )

            playerError?.let { message ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(16.dp),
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
                            color = Color(0xFFB3B3B8),
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        IosButton(
                            text = "Retry",
                            onClick = {
                                playerError = null
                                exoPlayer.prepare()
                            },
                            style = IosButtonStyle.Tonal,
                            height = 38.dp,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            IosSectionHeader("Quality")
            Spacer(Modifier.height(8.dp))
            PillSegmentedControl(
                options = qualityOptions.map { it.label },
                selectedIndex = qualityIndex,
                onSelect = { index ->
                    qualityIndex = index
                    onQualityChanged(index)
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
                        onClick = { subtitleIndex = -1 },
                    )
                    stream.subtitles.forEachIndexed { index, track ->
                        ChoiceChip(
                            label = subtitleName(track, index),
                            selected = subtitleIndex == index,
                            onClick = { subtitleIndex = index },
                        )
                    }
                }
            }
        }
    }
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
