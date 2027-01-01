package moe.hanimepp

data class MediaCard(
    val url: String,
    val title: String,
    val posterUrl: String,
    val slug: String = "",
    val thumbnailUrl: String = "",
    val brand: String = "",
    val views: String = "",
    val year: String = "",
    val releaseDate: String = "",
    val seriesTitle: String = "",
    val episodeNumber: Int = 0,
    val episodes: Int = 0,
    val duration: Int = 0,
    val isSeries: Boolean = false,
    val seasonCount: Int = 0,
    val seasonLabel: String = "",
) {
    val landscapeImageUrl: String
        get() = thumbnailUrl.ifBlank { posterUrl }

    val metaLine: String
        get() = buildList {
            if (brand.isNotBlank()) add(brand)
            if (year.isNotBlank()) add(year)
            if (views.isNotBlank()) add("$views views")
            if (isSeries && episodes > 0) add("$episodes eps")
            if (seasonLabel.isNotBlank()) add(seasonLabel)
        }.joinToString(" · ")
}

data class HomeSection(
    val id: String,
    val title: String,
    val items: List<MediaCard>,
)

data class HomeTag(
    val name: String,
    val slug: String,
    val videosCount: Int = 0,
)

data class HomeFeed(
    val sections: List<HomeSection>,
    val tags: List<HomeTag> = emptyList(),
)

data class BrowseTag(
    val name: String,
    val slug: String,
    val imageUrl: String = "",
    val description: String = "",
    val videosCount: Int = 0,
)

data class BrowseBrand(
    val name: String,
    val slug: String,
    val logoUrl: String = "",
    val videosCount: Int = 0,
)

data class BrowseFilters(
    val tags: List<BrowseTag> = emptyList(),
    val brands: List<BrowseBrand> = emptyList(),
    val years: List<Int> = emptyList(),
)

data class BrowseQuery(
    val sort: String = "recent",
    val tagSlug: String = "",
    val brandSlug: String = "",
    val year: Int = 0,
    val query: String = "",
    val page: Int = 1,
)

data class BrowsePage(
    val heading: String = "",
    val page: Int = 1,
    val lastPage: Int = 1,
    val total: Int = 0,
    val nextUrl: String = "",
    val videos: List<MediaCard> = emptyList(),
)

data class SeriesTag(
    val name: String,
    val slug: String,
)

data class Episode(
    val url: String,
    val title: String,
    val posterUrl: String,
    val number: Int,
    val thumbnailUrl: String = "",
)

data class SeriesDetail(
    val url: String,
    val title: String,
    val coverUrl: String,
    val synopsis: String,
    val year: String,
    val status: String,
    val brand: String,
    val views: String,
    val tags: List<SeriesTag>,
    val episodes: List<Episode>,
    val selectedEpisodeUrl: String = "",
)

data class PlaybackRequest(
    val series: SeriesDetail,
    val episode: Episode,
    val startPositionMs: Long = 0L,
    val clipPositionMs: Long? = null,
)

data class FavoriteSeries(
    val seriesUrl: String,
    val title: String,
    val posterUrl: String,
    val addedAt: Long,
)

data class WatchedSeries(
    val seriesUrl: String,
    val title: String,
    val posterUrl: String,
    val lastEpisodeTitle: String = "",
    val watchedAt: Long = 0L,
)

data class TimestampClip(
    val id: String,
    val seriesUrl: String,
    val seriesTitle: String,
    val posterUrl: String,
    val episodeUrl: String,
    val episodeTitle: String,
    val episodeNumber: Int,
    val positionMs: Long,
    val endPositionMs: Long,
    val durationMs: Long,
    val createdAt: Long,
) {
    val lengthMs: Long
        get() = (endPositionMs - positionMs).coerceAtLeast(0L)
}

data class WatchEntry(
    val episodeUrl: String,
    val episodeTitle: String,
    val episodeNumber: Int,
    val seriesUrl: String,
    val seriesTitle: String,
    val posterUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val progress: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

fun MediaCard.toPlaybackRequest(): PlaybackRequest {
    val episode = Episode(
        url = url,
        title = title,
        posterUrl = landscapeImageUrl,
        number = 1,
    )
    val series = SeriesDetail(
        url = url,
        title = title,
        coverUrl = posterUrl,
        synopsis = "",
        year = year,
        status = "",
        brand = brand,
        views = views,
        tags = emptyList(),
        episodes = listOf(episode),
    )
    return PlaybackRequest(series = series, episode = episode)
}

fun WatchEntry.toPlaybackRequest(): PlaybackRequest {
    val number = if (episodeNumber > 0) episodeNumber else 1
    val episode = Episode(
        url = episodeUrl,
        title = episodeTitle,
        posterUrl = posterUrl,
        number = number,
    )
    val series = SeriesDetail(
        url = seriesUrl.ifBlank { episodeUrl },
        title = seriesTitle.ifBlank { episodeTitle },
        coverUrl = posterUrl,
        synopsis = "",
        year = "",
        status = "",
        brand = "",
        views = "",
        tags = emptyList(),
        episodes = listOf(episode),
    )
    return PlaybackRequest(
        series = series,
        episode = episode,
        startPositionMs = positionMs.coerceAtLeast(0L),
    )
}

fun FavoriteSeries.toMediaCard(): MediaCard = MediaCard(
    url = seriesUrl,
    title = title,
    posterUrl = posterUrl,
    isSeries = true,
)

fun WatchedSeries.toMediaCard(): MediaCard = MediaCard(
    url = seriesUrl,
    title = title,
    posterUrl = posterUrl,
    isSeries = true,
)

/** Stable identifier for an upcoming episode/release entry. */
fun MediaCard.upcomingKey(): String = slug.ifBlank { "$url|$title" }

fun TimestampClip.toPlaybackRequest(): PlaybackRequest {
    val number = episodeNumber.coerceAtLeast(1)
    val episode = Episode(
        url = episodeUrl,
        title = episodeTitle,
        posterUrl = posterUrl,
        number = number,
    )
    val series = SeriesDetail(
        url = seriesUrl.ifBlank { episodeUrl },
        title = seriesTitle.ifBlank { episodeTitle },
        coverUrl = posterUrl,
        synopsis = "",
        year = "",
        status = "",
        brand = "",
        views = "",
        tags = emptyList(),
        episodes = listOf(episode),
    )
    return PlaybackRequest(
        series = series,
        episode = episode,
        startPositionMs = positionMs.coerceAtLeast(0L),
        clipPositionMs = positionMs.coerceAtLeast(0L),
    )
}

data class SubtitleTrack(
    val language: String,
    val label: String,
    val url: String,
    val isDefault: Boolean,
)

data class VideoVariant(
    val resolution: String,
    val width: Int,
    val height: Int,
    val bandwidth: Int,
    val url: String,
)

data class VideoStream(
    val pageUrl: String,
    val embedUrl: String,
    val streamUrl: String,
    val posterUrl: String,
    val subtitles: List<SubtitleTrack>,
    val variants: List<VideoVariant>,
)
