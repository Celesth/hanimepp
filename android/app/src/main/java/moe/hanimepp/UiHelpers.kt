package moe.hanimepp

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import moe.hanimepp.ui.components.GroupedCard
import moe.hanimepp.ui.components.IosButton
import moe.hanimepp.ui.components.IosButtonStyle
import moe.hanimepp.ui.components.SquirclePillShape
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Success<T>(val value: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}

data class QualityOption(
    val label: String,
    val height: Int,
)

val qualityOptions = listOf(
    QualityOption("Auto", 0),
    QualityOption("1080p", 1080),
    QualityOption("720p", 720),
    QualityOption("480p", 480),
    QualityOption("420p", 420),
)

val PosterShape = RoundedCornerShape(12.dp)
val CardShape = RoundedCornerShape(16.dp)

/** Fixed two-line title area so long titles cannot push sibling cards around. */
@Composable
fun cardTitleHeight(): Dp {
    val density = LocalDensity.current.density
    return if (density >= 2.5f) 34.dp else 24.dp
}

@Composable
fun cardTitleStyle(): TextStyle {
    val highDensity = LocalDensity.current.density >= 2.5f
    return MaterialTheme.typography.titleSmall.copy(
        fontSize = if (highDensity) 13.sp else 11.sp,
        lineHeight = if (highDensity) 16.sp else 11.sp,
        fontWeight = FontWeight.Medium,
    )
}

val CardMetaHeight = 16.dp

@Composable
fun SeasonBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    if (label.isBlank()) return
    Box(
        modifier = modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.74f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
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
fun PosterImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (url.isBlank()) {
        Box(
            modifier = modifier.background(Color(0xFF242426)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val context = LocalContext.current
    val request = remember(url) {
        val builder = ImageRequest.Builder(context)
            .data(url)
            .crossfade(true)
        NativeBridge.requestHeaders(mapOf("Referer" to "https://hanime.moe/"))
            .forEach { (name, value) -> builder.addHeader(name, value) }
        builder.build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier,
    )
}

/**
 * Adds a tactile spring zoom when pressed. Combined with the screen-level
 * AnimatedContent zoom this makes opening a card feel like it expands into the
 * next screen.
 */
@Composable
fun ZoomCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pressedScale: Float = 0.93f,
    revealKey: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "cardZoom",
    )
    Box(
        modifier = modifier
            .scrollReveal(revealKey = revealKey)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        content = content,
    )
}

@Composable
fun LandscapeVideoCard(
    card: MediaCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleHeight = cardTitleHeight()
    val titleStyle = cardTitleStyle()
    ZoomCard(
        onClick = onClick,
        modifier = modifier.width(246.dp),
        revealKey = "card:${card.url}",
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(CardShape)
                    .background(Color(0xFF1C1C1E)),
            ) {
                PosterImage(
                    url = card.landscapeImageUrl,
                    contentDescription = card.title,
                    modifier = Modifier.fillMaxSize(),
                )
                if (card.seasonLabel.isNotBlank()) {
                    SeasonBadge(
                        label = card.seasonLabel,
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                }
                if (card.duration > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = formatDuration(card.duration),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = card.title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(titleHeight),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = card.metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CardMetaHeight),
            )
        }
    }
}

@Composable
fun PortraitSeriesCard(
    card: MediaCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(140.dp),
) {
    val titleHeight = cardTitleHeight()
    val titleStyle = cardTitleStyle()
    ZoomCard(
        onClick = onClick,
        modifier = modifier,
        revealKey = "card:${card.url}",
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(CardShape)
                    .background(Color(0xFF1C1C1E)),
            ) {
                PosterImage(
                    url = card.posterUrl,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (card.seasonLabel.isNotBlank()) {
                    SeasonBadge(
                        label = card.seasonLabel,
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = card.title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(titleHeight),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = card.metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CardMetaHeight),
            )
        }
    }
}


@Composable
fun UpcomingReleaseCard(
    card: MediaCard,
    notified: Boolean,
    onOpen: () -> Unit,
    onToggleNotify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val date = parseReleaseDate(card.releaseDate)
    val released = date != null && date.isBefore(LocalDate.now())
    val titleHeight = cardTitleHeight()
    val titleStyle = cardTitleStyle()
    Column(
        modifier = modifier.width(150.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ZoomCard(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
            revealKey = "upcoming:${card.url}",
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(CardShape)
                        .background(Color(0xFF1C1C1E)),
                ) {
                    PosterImage(
                        url = card.posterUrl.ifBlank { card.thumbnailUrl },
                        contentDescription = card.title,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (card.releaseDate.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.76f))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = formatReleaseDate(card.releaseDate),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = card.title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(titleHeight),
                )
                if (card.seriesTitle.isNotBlank() && card.seriesTitle != card.title) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = card.seriesTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(CardMetaHeight),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (released) {
            Text(
                text = "Released",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            IosButton(
                text = if (notified) "Reminder on" else "Notify me",
                onClick = onToggleNotify,
                modifier = Modifier.fillMaxWidth(),
                style = if (notified) IosButtonStyle.Tonal else IosButtonStyle.Outline,
                height = 32.dp,
            )
        }
    }
}

fun parseReleaseDate(value: String): LocalDate? = try {
    if (value.isBlank()) null else LocalDate.parse(value.take(10))
} catch (_: Exception) {
    null
}

fun formatReleaseDate(value: String): String {
    val date = parseReleaseDate(value) ?: return value
    return date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
}


@Composable
fun ContinueWatchingCard(
    entry: WatchEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZoomCard(
        onClick = onClick,
        modifier = modifier.width(268.dp),
        revealKey = "continue:${entry.episodeUrl}",
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(CardShape)
                .background(Color(0xFF1C1C1E)),
        ) {
            PosterImage(
                url = entry.posterUrl,
                contentDescription = entry.episodeTitle,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.35f),
                                Color.Black.copy(alpha = 0.90f),
                            )
                        )
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = entry.episodeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.seriesTitle.isNotBlank() && entry.seriesTitle != entry.episodeTitle) {
                    Text(
                        text = entry.seriesTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { entry.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.28f),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${formatTime(entry.positionMs)} / ${formatTime(entry.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.76f),
                )
            }
        }
    }
}

/** Horizontal video card row (thumbnail on the left, text on the right). */
@Composable
fun HorizontalVideoRow(
    card: MediaCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZoomCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        revealKey = "row:${card.url}",
    ) {
        GroupedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(132.dp)
                        .aspectRatio(16f / 9f)
                        .clip(PosterShape)
                        .background(Color(0xFF242426)),
                ) {
                    PosterImage(
                        url = card.landscapeImageUrl,
                        contentDescription = card.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(cardTitleHeight() + 8.dp),
                    )
                    if (card.metaLine.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = card.metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (card.duration > 0) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = formatDuration(card.duration),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingCard(text: String, modifier: Modifier = Modifier) {
    GroupedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun MessageCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    GroupedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                IosButton(
                    text = actionText,
                    onClick = onAction,
                    style = IosButtonStyle.Tonal,
                    height = 40.dp,
                )
            }
        }
    }
}

@Composable
fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.onBackground
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    Box(
        modifier = modifier
            .clip(SquirclePillShape())
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun episodeNumber(episode: Episode, index: Int): Int =
    if (episode.number > 0) episode.number else index + 1

fun episodeTitle(episode: Episode, index: Int): String =
    episode.title.ifBlank { "Episode ${episodeNumber(episode, index)}" }

fun subtitleName(track: SubtitleTrack, index: Int): String {
    val label = track.label.trim()
    if (label.isNotEmpty()) {
        return label
    }
    val language = track.language.trim()
    if (language.isNotEmpty()) {
        return language.uppercase(Locale.getDefault())
    }
    return "Track ${index + 1}"
}

fun humanStatus(status: String): String =
    status.trim().replaceFirstChar { character ->
        if (character.isLowerCase()) character.titlecase(Locale.getDefault()) else character.toString()
    }

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatDuration(seconds: Int): String = formatTime(seconds.toLong() * 1000L)
