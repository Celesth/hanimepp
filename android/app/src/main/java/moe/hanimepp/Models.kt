package moe.hanimepp

data class SeriesCard(
    val url: String,
    val title: String,
    val posterUrl: String,
)

data class Episode(
    val url: String,
    val title: String,
    val posterUrl: String,
    val number: Int,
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
    val tags: List<String>,
    val episodes: List<Episode>,
)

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
