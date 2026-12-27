package moe.hanimepp

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.floatingBottomBarClearance

@Composable
fun VideosScreen(
    history: List<WatchEntry>,
    onContinueWatching: (WatchEntry) -> Unit,
    onSeriesClick: (MediaCard) -> Unit,
    onPlayVideo: (MediaCard) -> Unit,
) {
    var state by remember { mutableStateOf<LoadState<HomeFeed>>(LoadState.Loading) }
    var reloadToken by remember { mutableIntStateOf(0) }
    val motionBlur = rememberScrollMotionBlurState()

    LaunchedEffect(reloadToken) {
        state = LoadState.Loading
        state = try {
            LoadState.Success(NativeApi.fetchHome(forceRefresh = reloadToken > 0))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not load the home feed.")
        }
    }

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
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Image(
                    painter = painterResource(id = R.drawable.logo),
                    contentDescription = "hanimepp",
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .scrollReveal(
                            initialOffsetDp = 10f,
                            initialAlpha = 0.2f,
                            initialScale = 0.9f,
                        )
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Spacer(Modifier.height(10.dp))
                IosLargeTitle(
                    title = "Home",
                    subtitle = "hanimepp ${BuildConfig.VERSION_NAME}",
                    trailing = {
                        IosButton(
                            text = "Refresh",
                            onClick = { reloadToken++ },
                            style = IosButtonStyle.Tonal,
                            height = 38.dp,
                        )
                    },
                )
            }
        }

        if (history.isNotEmpty()) {
            item(key = "continue-header") {
                IosSectionHeader(
                    text = "Continue Watching",
                    trailing = {
                        Text(
                            text = "${history.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
            item(key = "continue-row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(history, key = { it.episodeUrl }) { entry ->
                        ContinueWatchingCard(
                            entry = entry,
                            onClick = { onContinueWatching(entry) },
                        )
                    }
                }
            }
        }

        when (val current = state) {
            LoadState.Loading -> item {
                LoadingCard("Loading videos…")
                Spacer(Modifier.height(6.dp))
            }

            is LoadState.Error -> item {
                MessageCard(
                    title = "Couldn't load videos",
                    message = current.message,
                    actionText = "Try again",
                    onAction = { reloadToken++ },
                )
            }

            is LoadState.Success -> {
                val sections = current.value.sections
                if (sections.isEmpty()) {
                    item {
                        MessageCard(
                            title = "No videos found",
                            message = "The homepage didn't list any sections. Try refreshing in a moment.",
                            actionText = "Refresh",
                            onAction = { reloadToken++ },
                        )
                    }
                } else {
                    sections.forEach { section ->
                        item(key = "section-header:${section.id}") {
                            IosSectionHeader(
                                text = section.title,
                                trailing = {
                                    Text(
                                        text = "${section.items.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                        item(key = "section-row:${section.id}") {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(section.items, key = { it.url }) { card ->
                                    if (card.isSeries) {
                                        PortraitSeriesCard(
                                            card = card,
                                            onClick = { onSeriesClick(card) },
                                        )
                                    } else {
                                        LandscapeVideoCard(
                                            card = card,
                                            onClick = { onPlayVideo(card) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
