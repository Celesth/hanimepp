package moe.hanimepp

import java.util.Locale

/**
 * Collapses cards that represent separate seasons of the same show
 * (for example `foo-season-1` and `foo-season-2`) into a single card while
 * keeping the latest season's URL so opening it loads the whole series.
 */
private val SeasonSlugPattern = Regex(
    """^(.+?)[-_\s]+season[-_\s]*(\d+)$""",
    RegexOption.IGNORE_CASE,
)

private val ShortSeasonSlugPattern = Regex(
    """^(.+?)[-_\s]+s(\d+)$""",
    RegexOption.IGNORE_CASE,
)

private val SeasonTitlePattern = Regex(
    """(?i)\s*[-–—:]?\s*season\s*\d+\s*$""",
)

private data class SeasonEntry(
    val season: Int,
    val card: MediaCard,
)

private data class SeasonMatch(
    val baseSlug: String,
    val season: Int,
)

private fun MediaCard.seasonMatch(): SeasonMatch? {
    val rawSlug = slug.ifBlank {
        url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
    }
    if (rawSlug.isBlank()) return null
    val slugValue = rawSlug.lowercase(Locale.US)
    val match = SeasonSlugPattern.matchEntire(slugValue)
        ?: ShortSeasonSlugPattern.matchEntire(slugValue)
        ?: return null
    val base = match.groupValues[1].trim('-', '_', ' ')
    val season = match.groupValues[2].toIntOrNull() ?: return null
    if (base.isBlank() || season <= 0) return null
    return SeasonMatch(baseSlug = base, season = season)
}

private fun cleanTitle(title: String): String =
    title.replace(SeasonTitlePattern, "").trim().ifBlank { title.trim() }

fun groupSeriesCards(cards: List<MediaCard>): List<MediaCard> {
    if (cards.size < 2) return cards

    val grouped = linkedMapOf<String, MutableList<SeasonEntry>>()
    val passthroughOrder = mutableListOf<Pair<String?, MediaCard>>()

    for (card in cards) {
        val mark = card.seasonMatch()
        if (mark == null) {
            passthroughOrder.add(null to card)
            continue
        }
        val key = mark.baseSlug
        val entries = grouped.getOrPut(key) {
            passthroughOrder.add(key to card)
            mutableListOf()
        }
        if (entries.none { sameCardUrl(it.card.url, card.url) }) {
            entries.add(SeasonEntry(season = mark.season, card = card))
        }
    }

    return passthroughOrder.map { (key, original) ->
        if (key == null) {
            original
        } else {
            val entries = grouped[key].orEmpty()
            if (entries.size < 2) {
                original
            } else {
                val sorted = entries.sortedBy { it.season }
                val latest = sorted.last().card
                val minSeason = sorted.first().season
                val maxSeason = sorted.last().season
                val label = if (minSeason == maxSeason) {
                    "Season $minSeason"
                } else {
                    "S$minSeason–S$maxSeason"
                }
                latest.copy(
                    title = cleanTitle(latest.title),
                    seasonCount = entries.size,
                    seasonLabel = label,
                    // Grouped season entries must open the series detail page
                    // even when the source card came from a video listing.
                    isSeries = true,
                )
            }
        }
    }
}

private fun sameCardUrl(a: String, b: String): Boolean =
    a.trimEnd('/') == b.trimEnd('/')
