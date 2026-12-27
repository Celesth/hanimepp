package moe.hanimepp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Lightweight persistent continue-watching list backed by SharedPreferences. */
class WatchHistoryStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("hanimepp_history", Context.MODE_PRIVATE)

    fun load(): List<WatchEntry> {
        val raw = preferences.getString(KEY_ENTRIES, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val episodeUrl = item.optString("episodeUrl", "")
                    if (episodeUrl.isBlank()) {
                        continue
                    }
                    add(
                        WatchEntry(
                            episodeUrl = episodeUrl,
                            episodeTitle = item.optString("episodeTitle", ""),
                            episodeNumber = item.optInt("episodeNumber", 0),
                            seriesUrl = item.optString("seriesUrl", ""),
                            seriesTitle = item.optString("seriesTitle", ""),
                            posterUrl = item.optString("posterUrl", ""),
                            positionMs = item.optLong("positionMs", 0L),
                            durationMs = item.optLong("durationMs", 0L),
                            updatedAt = item.optLong("updatedAt", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun touch(request: PlaybackRequest) {
        val entries = load().toMutableList()
        val existing = entries.firstOrNull { it.episodeUrl == request.episode.url }
        entries.removeAll { it.episodeUrl == request.episode.url }
        val entry = WatchEntry(
            episodeUrl = request.episode.url,
            episodeTitle = episodeTitle(request.episode, request.episode.number.coerceAtLeast(1) - 1),
            episodeNumber = request.episode.number,
            seriesUrl = request.series.url,
            seriesTitle = request.series.title,
            posterUrl = request.episode.posterUrl.ifBlank { request.series.coverUrl },
            positionMs = request.startPositionMs.coerceAtLeast(existing?.positionMs ?: 0L),
            durationMs = existing?.durationMs ?: 0L,
            updatedAt = System.currentTimeMillis(),
        )
        entries.add(0, entry)
        save(entries.take(MAX_ENTRIES))
    }

    fun updateProgress(request: PlaybackRequest, positionMs: Long, durationMs: Long) {
        val entries = load().toMutableList()
        val index = entries.indexOfFirst { it.episodeUrl == request.episode.url }
        if (index < 0) {
            return
        }
        val existing = entries[index]
        val effectiveDuration = if (durationMs > 0L) durationMs else existing.durationMs
        val position = positionMs.coerceAtLeast(0L)
        if (effectiveDuration > 0L && position > 0L) {
            val remaining = effectiveDuration - position
            val nearlyFinished = remaining <= 5_000L ||
                position.toFloat() / effectiveDuration.toFloat() >= 0.96f
            if (nearlyFinished) {
                entries.removeAt(index)
                save(entries)
                return
            }
        }
        entries[index] = existing.copy(
            positionMs = position,
            durationMs = effectiveDuration,
            updatedAt = System.currentTimeMillis(),
        )
        save(entries.sortedByDescending { it.updatedAt })
    }

    private fun save(entries: List<WatchEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("episodeUrl", entry.episodeUrl)
                    .put("episodeTitle", entry.episodeTitle)
                    .put("episodeNumber", entry.episodeNumber)
                    .put("seriesUrl", entry.seriesUrl)
                    .put("seriesTitle", entry.seriesTitle)
                    .put("posterUrl", entry.posterUrl)
                    .put("positionMs", entry.positionMs)
                    .put("durationMs", entry.durationMs)
                    .put("updatedAt", entry.updatedAt)
            )
        }
        preferences.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private companion object {
        const val KEY_ENTRIES = "entries"
        const val MAX_ENTRIES = 30
    }
}
