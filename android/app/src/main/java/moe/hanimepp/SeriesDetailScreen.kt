package moe.hanimepp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosPill
import moe.hanimepp.ui.components.IosSectionHeader

@Composable
fun SeriesDetailScreen(
    seriesUrl: String,
    isFavorite: (String) -> Boolean,
    onToggleFavorite: (SeriesDetail) -> Unit,
    onBack: () -> Unit,
    onPlay: (SeriesDetail, Episode) -> Unit,
    onTagClick: (String) -> Unit = {},
) {
    var state by remember(seriesUrl) { mutableStateOf<LoadState<SeriesDetail>>(LoadState.Loading) }
    var reloadToken by remember(seriesUrl) { mutableIntStateOf(0) }
    var selectedIndex by remember(seriesUrl) { mutableIntStateOf(-1) }
    val motionBlur = rememberScrollMotionBlurState()

    LaunchedEffect(seriesUrl, reloadToken) {
        state = LoadState.Loading
        state = try {
            LoadState.Success(NativeApi.fetchSeries(seriesUrl, forceRefresh = reloadToken > 0))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not load this series.")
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
            Spacer(Modifier.weight(1f))
            Text(
                text = "Details",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when (val current = state) {
            LoadState.Loading -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                LoadingCard("Loading series…")
            }

            is LoadState.Error -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                MessageCard(
                    title = "Couldn't load series",
                    message = current.message,
                    actionText = "Try again",
                    onAction = { reloadToken++ },
                )
            }

            is LoadState.Success -> {
                val series = current.value
                val initialIndex = series.episodes.indexOfFirst { episode ->
                    episode.url.trimEnd('/') == series.selectedEpisodeUrl.trimEnd('/')
                }.let { if (it >= 0) it else 0 }
                val effectiveIndex = if (series.episodes.isEmpty()) {
                    0
                } else {
                    if (selectedIndex in series.episodes.indices) selectedIndex else initialIndex
                }
                val selectedEpisode = series.episodes.getOrNull(effectiveIndex)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .scrollMotionBlur(motionBlur),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        item {
                            SeriesHeader(
                                series = series,
                                isFavorite = isFavorite(series.url),
                                onToggleFavorite = { onToggleFavorite(series) },
                                onTagClick = onTagClick,
                                modifier = Modifier.elementMotionBlur(motionBlur),
                            )
                        }
                        if (series.synopsis.isNotBlank()) {
                            item {
                                Column {
                                    IosSectionHeader(
                                        text = "Synopsis",
                                        modifier = Modifier.elementMotionBlur(motionBlur),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    GroupedCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .elementMotionBlur(motionBlur)
                                    ) {
                                        Text(
                                            text = series.synopsis,
                                            modifier = Modifier.padding(16.dp),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            IosSectionHeader(
                                text = "Episodes (${series.episodes.size})",
                                modifier = Modifier.elementMotionBlur(motionBlur),
                            )
                        }
                        if (series.episodes.isEmpty()) {
                            item {
                                MessageCard(
                                    title = "No episodes",
                                    message = "This series doesn't have any playable episodes yet.",
                                    modifier = Modifier.elementMotionBlur(motionBlur),
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = series.episodes,
                                key = { index, episode -> "$index:${episode.url}" },
                            ) { index, episode ->
                                EpisodeRow(
                                    episode = episode,
                                    index = index,
                                    selected = index == effectiveIndex,
                                    posterFallback = series.coverUrl,
                                    onClick = { selectedIndex = index },
                                    modifier = Modifier.elementMotionBlur(motionBlur),
                                )
                            }
                        }
                    }

                    if (selectedEpisode != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            IosButton(
                                text = "Play Episode ${episodeNumber(selectedEpisode, effectiveIndex)}",
                                onClick = { onPlay(series, selectedEpisode) },
                                icon = Icons.Filled.PlayArrow,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesHeader(
    series: SeriesDetail,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onTagClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .scrollReveal(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .width(176.dp)
                .aspectRatio(2f / 3f)
                .clip(PosterShape)
                .background(Color(0xFF1C1C1E)),
        ) {
            PosterImage(
                url = series.coverUrl,
                contentDescription = series.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = series.title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        val metadata = buildList {
            if (series.brand.isNotBlank()) add(series.brand)
            if (series.year.isNotBlank()) add(series.year)
            if (series.status.isNotBlank()) add(humanStatus(series.status))
            if (series.views.isNotBlank()) add("${series.views} views")
        }
        if (metadata.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = metadata.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (series.tags.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                series.tags.forEach { tag ->
                    IosPill(
                        text = tag.name,
                        container = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                        content = MaterialTheme.colorScheme.onBackground,
                        onClick = { onTagClick(tag.slug) },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IosButton(
                text = if (isFavorite) "In Your library" else "Add to Your library",
                onClick = onToggleFavorite,
                icon = if (isFavorite) Icons.Filled.Check else null,
                style = if (isFavorite) IosButtonStyle.Tonal else IosButtonStyle.Primary,
                height = 42.dp,
                modifier = Modifier.weight(1f),
            )
            IosButton(
                text = "Share",
                onClick = { ShareUtils.shareSeries(context, series) },
                style = IosButtonStyle.Tonal,
                height = 42.dp,
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    index: Int,
    selected: Boolean,
    posterFallback: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZoomCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        pressedScale = 0.965f,
    ) {
        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(118.dp)
                        .aspectRatio(16f / 9f)
                        .clip(PosterShape)
                        .background(Color(0xFF242426)),
                ) {
                    PosterImage(
                        url = episode.thumbnailUrl.ifBlank {
                            episode.posterUrl.ifBlank { posterFallback }
                        },
                        contentDescription = episodeTitle(episode, index),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Episode ${episodeNumber(episode, index)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = episodeTitle(episode, index),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (selected) "Selected" else "Tap to select",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (selected) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
    }
}
