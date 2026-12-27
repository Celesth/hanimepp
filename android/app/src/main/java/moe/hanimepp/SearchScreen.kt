package moe.hanimepp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosLargeTitle
import moe.hanimepp.ui.components.IosSectionHeader
import moe.hanimepp.ui.components.SquirclePillShape
import moe.hanimepp.ui.components.bitChordTextFieldColors
import moe.hanimepp.ui.components.floatingBottomBarClearance

@Composable
fun SearchScreen(onMediaClick: (MediaCard) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var state by remember { mutableStateOf<LoadState<List<MediaCard>>?>(null) }
    var lastQuery by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val motionBlur = rememberScrollMotionBlurState()

    val submit: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val directUrl = directContentUrl(trimmed)
            if (directUrl != null) {
                // A pasted video/series URL opens the details tab instead of
                // immediately starting playback.
                onMediaClick(
                    MediaCard(
                        url = directUrl,
                        title = "",
                        posterUrl = "",
                        isSeries = directUrl.contains("/series/"),
                    )
                )
            } else {
                lastQuery = trimmed
                state = LoadState.Loading
                scope.launch {
                    state = try {
                        LoadState.Success(NativeApi.search(trimmed))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        LoadState.Error(error.message ?: "Search failed.")
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp),
        ) {
            IosLargeTitle(
                title = "Search",
                subtitle = "Find videos on hanime.moe",
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = SquirclePillShape(),
                    placeholder = { Text("Search titles or paste a URL…") },
                    colors = bitChordTextFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                )
                IosButton(
                    text = "Search",
                    onClick = submit,
                    icon = Icons.Filled.Search,
                    height = 54.dp,
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .scrollMotionBlur(motionBlur),
        ) {
            when (val current = state) {
                null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    LoadingCard(
                        text = "Search hanime.moe for a title, keyword or content URL.",
                        modifier = Modifier.elementMotionBlur(motionBlur),
                    )
                }

                LoadState.Loading -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    LoadingCard(
                        text = "Searching for \"$lastQuery\"…",
                        modifier = Modifier.elementMotionBlur(motionBlur),
                    )
                }

                is LoadState.Error -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                ) {
                    MessageCard(
                        title = "Search failed",
                        message = current.message,
                        modifier = Modifier.elementMotionBlur(motionBlur),
                        actionText = "Try again",
                        onAction = submit,
                    )
                }

                is LoadState.Success -> {
                    val results = current.value
                    if (results.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                        ) {
                            MessageCard(
                                title = "No matches",
                                message = "Nothing matched \"$lastQuery\". Try a different title or keyword.",
                                modifier = Modifier.elementMotionBlur(motionBlur),
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 126.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = floatingBottomBarClearance(),
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                IosSectionHeader(
                                    text = "Results for \"$lastQuery\" (${results.size})",
                                    modifier = Modifier.elementMotionBlur(motionBlur),
                                )
                            }
                            items(results, key = { it.url }) { card ->
                                PortraitSeriesCard(
                                    card = card.copy(
                                        posterUrl = card.posterUrl.ifBlank { card.thumbnailUrl },
                                        isSeries = true,
                                    ),
                                    onClick = { onMediaClick(card) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .elementMotionBlur(motionBlur),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun directContentUrl(input: String): String? {
    val text = input.trim()
    val url = when {
        text.startsWith("http://") || text.startsWith("https://") -> text
        text.startsWith("/videos/") || text.startsWith("/series/") -> "https://hanime.moe$text"
        text.startsWith("hanime.moe/") || text.startsWith("www.hanime.moe/") -> "https://$text"
        else -> return null
    }
    val host = url.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
    if (host != "hanime.moe" && host != "www.hanime.moe") {
        return null
    }
    return if (url.contains("/videos/") || url.contains("/series/")) url else null
}
