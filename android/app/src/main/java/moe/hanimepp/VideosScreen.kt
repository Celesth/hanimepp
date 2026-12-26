package moe.hanimepp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.floatingBottomBarClearance

@Composable
fun VideosScreen(onSeriesClick: (SeriesCard) -> Unit) {
    var state by remember { mutableStateOf<LoadState<List<SeriesCard>>>(LoadState.Loading) }
    var reloadToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadToken) {
        state = LoadState.Loading
        state = try {
            LoadState.Success(NativeApi.fetchNewReleases())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not load New Releases.")
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = floatingBottomBarClearance(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            IosLargeTitle(
                title = "Videos",
                subtitle = "New Releases · hanimepp ${BuildConfig.VERSION_NAME}",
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

        when (val current = state) {
            LoadState.Loading -> item {
                LoadingCard("Loading New Releases…")
            }

            is LoadState.Error -> item {
                MessageCard(
                    title = "Couldn't load New Releases",
                    message = current.message,
                    actionText = "Try again",
                    onAction = { reloadToken++ },
                )
            }

            is LoadState.Success -> {
                item {
                    IosSectionHeader("New Releases (${current.value.size})")
                }
                if (current.value.isEmpty()) {
                    item {
                        MessageCard(
                            title = "No releases found",
                            message = "The homepage didn't list any series. Try refreshing in a moment.",
                            actionText = "Refresh",
                            onAction = { reloadToken++ },
                        )
                    }
                } else {
                    items(current.value, key = { it.url }) { card ->
                        SeriesRow(card = card, onClick = { onSeriesClick(card) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesRow(card: SeriesCard, onClick: () -> Unit) {
    GroupedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PosterImage(
                url = card.posterUrl,
                contentDescription = card.title,
                modifier = Modifier
                    .width(72.dp)
                    .height(100.dp)
                    .clip(PosterShape),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Series",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
