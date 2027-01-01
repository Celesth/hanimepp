package moe.hanimepp

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.floatingBottomBarClearance

private val browseSorts = listOf(
    "recent" to "Recent",
    "released" to "Newest",
    "views" to "Most viewed",
    "likes" to "Most liked",
    "trending" to "Trending",
    "alpha" to "A-Z",
)

@Composable
fun BrowseScreen(
    initialTag: String = "",
    onBack: () -> Unit,
    onMediaClick: (MediaCard) -> Unit,
) {
    val motionBlur = rememberScrollMotionBlurState()
    val scope = rememberCoroutineScope()

    var filtersState by remember { mutableStateOf<LoadState<BrowseFilters>>(LoadState.Loading) }
    var resultsState by remember { mutableStateOf<LoadState<BrowsePage>>(LoadState.Loading) }
    var sort by rememberSaveable { mutableStateOf("recent") }
    var tagSlug by rememberSaveable { mutableStateOf(initialTag) }
    var brandSlug by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf(0) }
    var reloadToken by rememberSaveable { mutableIntStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reloadToken) {
        filtersState = LoadState.Loading
        filtersState = try {
            LoadState.Success(NativeApi.fetchBrowseFilters(forceRefresh = reloadToken > 0))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not load browse filters.")
        }
    }

    LaunchedEffect(sort, tagSlug, brandSlug, year, reloadToken) {
        loadMoreError = null
        resultsState = LoadState.Loading
        resultsState = try {
            LoadState.Success(
                NativeApi.fetchBrowsePage(
                    query = BrowseQuery(
                        sort = sort,
                        tagSlug = tagSlug,
                        brandSlug = brandSlug,
                        year = year,
                        page = 1,
                    ),
                    forceRefresh = reloadToken > 0,
                )
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LoadState.Error(error.message ?: "Could not load browse videos.")
        }
    }

    val groupedVideos = remember((resultsState as? LoadState.Success)?.value?.videos) {
        (resultsState as? LoadState.Success)?.value?.videos?.let { groupSeriesCards(it) }.orEmpty()
    }

    val loadMore: () -> Unit = {
        val current = (resultsState as? LoadState.Success)?.value
        if (current != null && !loadingMore && current.page < current.lastPage) {
            loadingMore = true
            loadMoreError = null
            scope.launch {
                try {
                    val next = NativeApi.fetchBrowsePage(
                        BrowseQuery(
                            sort = sort,
                            tagSlug = tagSlug,
                            brandSlug = brandSlug,
                            year = year,
                            page = current.page + 1,
                        )
                    )
                    resultsState = LoadState.Success(
                        current.copy(
                            page = next.page,
                            lastPage = next.lastPage,
                            total = next.total,
                            nextUrl = next.nextUrl,
                            videos = current.videos + next.videos,
                        )
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    loadMoreError = error.message ?: "Could not load the next page."
                } finally {
                    loadingMore = false
                }
            }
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
                text = "Browse",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 126.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .scrollMotionBlur(motionBlur),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = floatingBottomBarClearance(),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .elementMotionBlur(motionBlur),
                ) {
                    IosLargeTitle(
                        title = "Browse",
                        subtitle = "Tags, studios, years and sorted videos from hanime.moe",
                        trailing = {
                            IosButton(
                                text = "Refresh",
                                onClick = { reloadToken++ },
                                style = IosButtonStyle.Tonal,
                                height = 38.dp,
                            )
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                    IosSectionHeader("Sort")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        browseSorts.forEach { (id, label) ->
                            ChoiceChip(
                                label = label,
                                selected = sort == id,
                                onClick = { sort = id },
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    when (val filters = filtersState) {
                        LoadState.Loading -> Text(
                            text = "Loading filters...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        is LoadState.Error -> Text(
                            text = filters.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )

                        is LoadState.Success -> {
                            val value = filters.value
                            if (value.years.isNotEmpty()) {
                                IosSectionHeader("Year")
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ChoiceChip(
                                        label = "All",
                                        selected = year == 0,
                                        onClick = { year = 0 },
                                    )
                                    value.years.forEach { option ->
                                        ChoiceChip(
                                            label = option.toString(),
                                            selected = year == option,
                                            onClick = { year = option },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                            }

                            if (value.tags.isNotEmpty()) {
                                IosSectionHeader("Tags")
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ChoiceChip(
                                        label = "All",
                                        selected = tagSlug.isBlank(),
                                        onClick = { tagSlug = "" },
                                    )
                                    value.tags.forEach { tag ->
                                        ChoiceChip(
                                            label = tag.name,
                                            selected = tagSlug == tag.slug,
                                            onClick = {
                                                tagSlug = if (tagSlug == tag.slug) "" else tag.slug
                                            },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                            }

                            if (value.brands.isNotEmpty()) {
                                IosSectionHeader("Studios")
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ChoiceChip(
                                        label = "All",
                                        selected = brandSlug.isBlank(),
                                        onClick = { brandSlug = "" },
                                    )
                                    value.brands.forEach { brand ->
                                        ChoiceChip(
                                            label = brand.name,
                                            selected = brandSlug == brand.slug,
                                            onClick = {
                                                brandSlug = if (brandSlug == brand.slug) "" else brand.slug
                                            },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }
            }

            when (val results = resultsState) {
                LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                    LoadingCard("Loading browse videos...")
                }

                is LoadState.Error -> item(span = { GridItemSpan(maxLineSpan) }) {
                    MessageCard(
                        title = "Couldn't load browse",
                        message = results.message,
                        actionText = "Try again",
                        onAction = { reloadToken++ },
                    )
                }

                is LoadState.Success -> {
                    val page = results.value
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(modifier = Modifier.elementMotionBlur(motionBlur)) {
                            IosSectionHeader(
                                text = buildString {
                                    append(page.heading.ifBlank { "Videos" })
                                    if (page.total > 0) append(" · ${page.total} videos")
                                }
                            )
                            val activeFilters = buildList {
                                if (tagSlug.isNotBlank()) add("Tag: $tagSlug")
                                if (brandSlug.isNotBlank()) add("Studio: $brandSlug")
                                if (year > 0) add("Year: $year")
                            }
                            if (activeFilters.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = activeFilters.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (page.videos.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            MessageCard(
                                title = "No videos match",
                                message = "Try clearing a tag, studio or year filter.",
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = groupedVideos,
                            key = { index, card -> "${card.url}:$index" },
                        ) { _, card ->
                            val displayCard = card.copy(
                                posterUrl = card.posterUrl.ifBlank { card.thumbnailUrl },
                                isSeries = true,
                            )
                            PortraitSeriesCard(
                                card = displayCard,
                                onClick = { onMediaClick(displayCard) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .elementMotionBlur(motionBlur),
                            )
                        }
                    }

                    if (page.page < page.lastPage) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .elementMotionBlur(motionBlur),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (loadingMore) {
                                    LoadingCard("Loading page ${page.page + 1}...")
                                } else {
                                    IosButton(
                                        text = "Load more (${page.page} / ${page.lastPage})",
                                        onClick = loadMore,
                                        style = IosButtonStyle.Tonal,
                                        height = 42.dp,
                                    )
                                }
                                loadMoreError?.let { message ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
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
