package moe.hanimepp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.floatingBottomBarClearance

private sealed interface DownloadState {
    data object Idle : DownloadState
    data class Working(val progress: Float) : DownloadState
    data class Done(val location: String) : DownloadState
    data class Failed(val message: String) : DownloadState
}

@Composable
fun LibraryScreen(
    favorites: List<FavoriteSeries>,
    history: List<WatchEntry>,
    watched: List<WatchedSeries>,
    clips: List<TimestampClip>,
    onFavoriteClick: (FavoriteSeries) -> Unit,
    onContinueWatching: (WatchEntry) -> Unit,
    onWatchedClick: (WatchedSeries) -> Unit,
    onClipClick: (TimestampClip) -> Unit,
    onRemoveClip: (TimestampClip) -> Unit,
    onRemoveFavorite: (FavoriteSeries) -> Unit,
    onRemoveWatched: (WatchedSeries) -> Unit,
) {
    val motionBlur = rememberScrollMotionBlurState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .scrollMotionBlur(motionBlur),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = floatingBottomBarClearance(),
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "library-title") {
            IosLargeTitle(
                title = "Your library",
                subtitle = "Favorites, Continue Watching, Watched and timestamped clips",
            )
        }

        item(key = "favorites-header") {
            IosSectionHeader(
                text = "Favorites",
                modifier = Modifier.elementMotionBlur(motionBlur),
                trailing = { CountLabel(favorites.size) },
            )
        }
        if (favorites.isEmpty()) {
            item(key = "favorites-empty") {
                MessageCard(
                    title = "No favorites yet",
                    message = "Open a series and tap Add to Your library to keep it here.",
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
            }
        } else {
            item(key = "favorites-row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(favorites, key = { it.seriesUrl }) { favorite ->
                        Column(
                            modifier = Modifier.elementMotionBlur(motionBlur),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PortraitSeriesCard(
                                card = favorite.toMediaCard(),
                                onClick = { onFavoriteClick(favorite) },
                            )
                            IosButton(
                                text = "Remove",
                                onClick = { onRemoveFavorite(favorite) },
                                style = IosButtonStyle.Outline,
                                height = 30.dp,
                            )
                        }
                    }
                }
            }
        }

        item(key = "continue-header") {
            IosSectionHeader(
                text = "Continue Watching",
                modifier = Modifier.elementMotionBlur(motionBlur),
                trailing = { CountLabel(history.size) },
            )
        }
        if (history.isEmpty()) {
            item(key = "continue-empty") {
                MessageCard(
                    title = "Nothing in progress",
                    message = "Start any episode and your place will show up here as well.",
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
            }
        } else {
            item(key = "continue-row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(history, key = { it.episodeUrl }) { entry ->
                        ContinueWatchingCard(
                            entry = entry,
                            onClick = { onContinueWatching(entry) },
                            modifier = Modifier.elementMotionBlur(motionBlur),
                        )
                    }
                }
            }
        }

        item(key = "watched-header") {
            IosSectionHeader(
                text = "Watched",
                modifier = Modifier.elementMotionBlur(motionBlur),
                trailing = { CountLabel(watched.size) },
            )
        }
        if (watched.isEmpty()) {
            item(key = "watched-empty") {
                MessageCard(
                    title = "No watched series yet",
                    message = "Series you start watching stay here permanently until you remove them.",
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
            }
        } else {
            item(key = "watched-row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(watched, key = { it.seriesUrl }) { entry ->
                        Column(
                            modifier = Modifier
                                .elementMotionBlur(motionBlur)
                                .width(140.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PortraitSeriesCard(
                                card = entry.toMediaCard(),
                                onClick = { onWatchedClick(entry) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (entry.lastEpisodeTitle.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Last: ${entry.lastEpisodeTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IosButton(
                                text = "Remove",
                                onClick = { onRemoveWatched(entry) },
                                style = IosButtonStyle.Outline,
                                height = 30.dp,
                            )
                        }
                    }
                }
            }
        }

        item(key = "clips-header") {
            IosSectionHeader(
                text = "Clips",
                modifier = Modifier.elementMotionBlur(motionBlur),
                trailing = { CountLabel(clips.size) },
            )
        }
        if (clips.isEmpty()) {
            item(key = "clips-empty") {
                MessageCard(
                    title = "No clips yet",
                    message = "While watching, tap Clip to timestamp the current moment and download that part later.",
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
            }
        } else {
            items(clips, key = { it.id }) { clip ->
                ClipCard(
                    clip = clip,
                    onPlay = { onClipClick(clip) },
                    onRemove = { onRemoveClip(clip) },
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
            }
        }
    }
}

@Composable
private fun CountLabel(count: Int) {
    Text(
        text = "$count",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ClipCard(
    clip: TimestampClip,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadState by remember(clip.id) { mutableStateOf<DownloadState>(DownloadState.Idle) }

    ZoomCard(
        onClick = onPlay,
        modifier = modifier.fillMaxWidth(),
        pressedScale = 0.98f,
    ) {
        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(78.dp)
                        .aspectRatio(2f / 3f)
                        .clip(PosterShape)
                        .background(Color(0xFF242426)),
                ) {
                    PosterImage(
                        url = clip.posterUrl,
                        contentDescription = clip.seriesTitle,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = clip.seriesTitle.ifBlank { clip.episodeTitle },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (clip.episodeTitle.isNotBlank() &&
                        clip.episodeTitle != clip.seriesTitle
                    ) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = clip.episodeTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    TimestampCapsule(
                        timestampMs = clip.positionMs,
                        suffix = if (clip.lengthMs > 0L) {
                            "${formatTime(clip.lengthMs)} clip"
                        } else {
                            null
                        },
                        container = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                        content = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val label = when (val current = downloadState) {
                            DownloadState.Idle -> "Download clip"
                            is DownloadState.Working -> "Downloading ${(current.progress * 100).toInt()}%"
                            is DownloadState.Done -> "Downloaded"
                            is DownloadState.Failed -> "Retry download"
                        }
                        IosButton(
                            text = label,
                            onClick = {
                                if (downloadState !is DownloadState.Working &&
                                    downloadState !is DownloadState.Done
                                ) {
                                    downloadState = DownloadState.Working(0f)
                                    scope.launch {
                                        downloadState = try {
                                            val location = ClipDownloader.downloadClip(
                                                context = context,
                                                clip = clip,
                                            ) { value ->
                                                downloadState = DownloadState.Working(value)
                                            }
                                            DownloadState.Done(location)
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            DownloadState.Failed(
                                                error.message ?: "Could not download this clip."
                                            )
                                        }
                                    }
                                }
                            },
                            style = IosButtonStyle.Tonal,
                            height = 34.dp,
                            enabled = downloadState !is DownloadState.Working &&
                                downloadState !is DownloadState.Done,
                        )
                        IosButton(
                            text = "Remove",
                            onClick = onRemove,
                            style = IosButtonStyle.Outline,
                            height = 34.dp,
                            enabled = downloadState !is DownloadState.Working,
                        )
                    }
                    when (val current = downloadState) {
                        is DownloadState.Done -> {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Saved to ${current.location}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        is DownloadState.Failed -> {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = current.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}
