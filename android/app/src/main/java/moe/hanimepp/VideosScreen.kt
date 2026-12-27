package moe.hanimepp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.floatingBottomBarClearance

@Composable
fun VideosScreen(
    history: List<WatchEntry>,
    notifiedReleaseKeys: Set<String>,
    onContinueWatching: (WatchEntry) -> Unit,
    onSeriesClick: (MediaCard) -> Unit,
    onPlayVideo: (MediaCard) -> Unit,
    onToggleReleaseNotify: (MediaCard, Boolean) -> Unit,
    onUpcomingLoaded: (List<MediaCard>) -> Unit,
    onOpenBrowse: (String?) -> Unit,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<LoadState<HomeFeed>>(LoadState.Loading) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var pendingNotifyCard by remember { mutableStateOf<MediaCard?>(null) }
    val motionBlur = rememberScrollMotionBlurState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val card = pendingNotifyCard
        pendingNotifyCard = null
        if (card != null) {
            if (granted) {
                onToggleReleaseNotify(card, true)
            } else {
                Toast.makeText(
                    context,
                    "Notification permission is needed for release reminders.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val toggleReleaseNotify: (MediaCard) -> Unit = { card ->
        if (card.upcomingKey() in notifiedReleaseKeys) {
            onToggleReleaseNotify(card, false)
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotifyCard = card
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onToggleReleaseNotify(card, true)
        }
    }

    LaunchedEffect(reloadToken) {
        state = LoadState.Loading
        try {
            val feed = NativeApi.fetchHome(forceRefresh = reloadToken > 0)
            state = LoadState.Success(feed)
            onUpcomingLoaded(
                feed.sections.firstOrNull { it.id == "upcoming" }?.items.orEmpty()
            )
            // Additional discovery rows load after the main feed is visible.
            val extras = NativeApi.fetchHomeExtraSections(forceRefresh = reloadToken > 0)
            if (extras.isNotEmpty()) {
                val existingIds = feed.sections.map { it.id }.toSet()
                state = LoadState.Success(
                    feed.copy(
                        sections = feed.sections + extras.filterNot { it.id in existingIds }
                    )
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            state = LoadState.Error(error.message ?: "Could not load the home feed.")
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
                        .elementMotionBlur(motionBlur)
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Spacer(Modifier.height(10.dp))
                IosLargeTitle(
                    title = "Home",
                    subtitle = "hanimepp ${BuildConfig.VERSION_NAME}",
                    modifier = Modifier.elementMotionBlur(motionBlur),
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
                    modifier = Modifier.elementMotionBlur(motionBlur),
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
                    itemsIndexed(history, key = { _, entry -> entry.episodeUrl }) { _, entry ->
                        ContinueWatchingCard(
                            entry = entry,
                            onClick = { onContinueWatching(entry) },
                            modifier = Modifier.elementMotionBlur(motionBlur),
                        )
                    }
                }
            }
        }

        item(key = "browse-shortcut") {
            GroupedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .elementMotionBlur(motionBlur),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Browse the catalogue",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Filter by tag, studio, year and sort order on the hanime.moe browse page.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IosButton(
                        text = "Browse",
                        onClick = { onOpenBrowse(null) },
                        style = IosButtonStyle.Tonal,
                        height = 38.dp,
                    )
                }
            }
        }

        when (val current = state) {
            LoadState.Loading -> item {
                LoadingCard(
                    text = "Loading videos…",
                    modifier = Modifier.elementMotionBlur(motionBlur),
                )
                Spacer(Modifier.height(6.dp))
            }

            is LoadState.Error -> item {
                MessageCard(
                    title = "Couldn't load videos",
                    message = current.message,
                    modifier = Modifier.elementMotionBlur(motionBlur),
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
                            modifier = Modifier.elementMotionBlur(motionBlur),
                            actionText = "Refresh",
                            onAction = { reloadToken++ },
                        )
                    }
                } else {
                    sections.forEach { section ->
                        item(key = "section-header:${section.id}") {
                            IosSectionHeader(
                                text = section.title,
                                modifier = Modifier.elementMotionBlur(motionBlur),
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
                                itemsIndexed(
                                    items = section.items,
                                    key = { index, card ->
                                        "${section.id}:$index:${card.upcomingKey()}"
                                    },
                                ) { _, card ->
                                    if (section.id == "upcoming") {
                                        UpcomingReleaseCard(
                                            card = card,
                                            notified = card.upcomingKey() in notifiedReleaseKeys,
                                            onOpen = { onSeriesClick(card) },
                                            onToggleNotify = { toggleReleaseNotify(card) },
                                            modifier = Modifier.elementMotionBlur(motionBlur),
                                        )
                                    } else if (card.isSeries) {
                                        PortraitSeriesCard(
                                            card = card,
                                            onClick = { onSeriesClick(card) },
                                            modifier = Modifier.elementMotionBlur(motionBlur),
                                        )
                                    } else {
                                        LandscapeVideoCard(
                                            card = card,
                                            onClick = { onPlayVideo(card) },
                                            modifier = Modifier.elementMotionBlur(motionBlur),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (current.value.tags.isNotEmpty()) {
                    item(key = "home-tags-header") {
                        IosSectionHeader(
                            text = "Browse by Tag",
                            modifier = Modifier.elementMotionBlur(motionBlur),
                            trailing = {
                                Text(
                                    text = "${current.value.tags.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    item(key = "home-tags-row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            current.value.tags.forEach { tag ->
                                ChoiceChip(
                                    label = tag.name,
                                    selected = false,
                                    onClick = { onOpenBrowse(tag.slug) },
                                    modifier = Modifier.elementMotionBlur(motionBlur),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
