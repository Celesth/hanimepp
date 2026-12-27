package moe.hanimepp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Persistent favorites and timestamped clips, backed by SharedPreferences. */
class LibraryStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("hanimepp_library", Context.MODE_PRIVATE)

    fun loadFavorites(): List<FavoriteSeries> {
        val raw = preferences.getString(KEY_FAVORITES, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val url = item.optString("seriesUrl", "")
                    if (url.isBlank()) continue
                    add(
                        FavoriteSeries(
                            seriesUrl = url,
                            title = item.optString("title", ""),
                            posterUrl = item.optString("posterUrl", ""),
                            addedAt = item.optLong("addedAt", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.addedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadWatched(): List<WatchedSeries> {
        val raw = preferences.getString(KEY_WATCHED, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val url = item.optString("seriesUrl", "")
                    if (url.isBlank()) continue
                    add(
                        WatchedSeries(
                            seriesUrl = url,
                            title = item.optString("title", ""),
                            posterUrl = item.optString("posterUrl", ""),
                            lastEpisodeTitle = item.optString("lastEpisodeTitle", ""),
                            watchedAt = item.optLong("watchedAt", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.watchedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Records a watched series. Unlike Continue Watching entries, watched
     * series are never removed automatically; only the user can remove them.
     */
    fun markWatched(
        seriesUrl: String,
        title: String,
        posterUrl: String,
        episodeTitle: String = "",
    ) {
        if (seriesUrl.isBlank()) return
        val watched = loadWatched().toMutableList()
        val existing = watched.firstOrNull { sameSeries(it.seriesUrl, seriesUrl) }
        watched.removeAll { sameSeries(it.seriesUrl, seriesUrl) }
        watched.add(
            0,
            WatchedSeries(
                seriesUrl = seriesUrl,
                title = title.ifBlank { existing?.title.orEmpty().ifBlank { "Untitled series" } },
                posterUrl = posterUrl.ifBlank { existing?.posterUrl.orEmpty() },
                lastEpisodeTitle = episodeTitle.ifBlank { existing?.lastEpisodeTitle.orEmpty() },
                watchedAt = System.currentTimeMillis(),
            )
        )
        saveWatched(watched.sortedByDescending { it.watchedAt })
    }

    fun removeWatched(seriesUrl: String) {
        saveWatched(loadWatched().filterNot { sameSeries(it.seriesUrl, seriesUrl) })
    }

    fun loadClips(): List<TimestampClip> {
        val raw = preferences.getString(KEY_CLIPS, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id", "")
                    val episodeUrl = item.optString("episodeUrl", "")
                    if (id.isBlank() || episodeUrl.isBlank()) continue
                    add(
                        TimestampClip(
                            id = id,
                            seriesUrl = item.optString("seriesUrl", ""),
                            seriesTitle = item.optString("seriesTitle", ""),
                            posterUrl = item.optString("posterUrl", ""),
                            episodeUrl = episodeUrl,
                            episodeTitle = item.optString("episodeTitle", ""),
                            episodeNumber = item.optInt("episodeNumber", 0),
                            positionMs = item.optLong("positionMs", 0L),
                            endPositionMs = item.optLong("endPositionMs", 0L),
                            durationMs = item.optLong("durationMs", 0L),
                            createdAt = item.optLong("createdAt", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isFavorite(seriesUrl: String): Boolean =
        loadFavorites().any { sameSeries(it.seriesUrl, seriesUrl) }

    /** Adds or removes a favorite and returns true when it is now favorited. */
    fun toggleFavorite(seriesUrl: String, title: String, posterUrl: String): Boolean {
        val favorites = loadFavorites().toMutableList()
        val existing = favorites.firstOrNull { sameSeries(it.seriesUrl, seriesUrl) }
        if (existing != null) {
            favorites.removeAll { sameSeries(it.seriesUrl, seriesUrl) }
            saveFavorites(favorites)
            return false
        }
        favorites.add(
            FavoriteSeries(
                seriesUrl = seriesUrl,
                title = title.ifBlank { "Untitled series" },
                posterUrl = posterUrl,
                addedAt = System.currentTimeMillis(),
            )
        )
        saveFavorites(favorites)
        return true
    }

    fun removeFavorite(seriesUrl: String) {
        val favorites = loadFavorites().filterNot { sameSeries(it.seriesUrl, seriesUrl) }
        saveFavorites(favorites)
    }

    fun addClip(
        seriesUrl: String,
        seriesTitle: String,
        posterUrl: String,
        episodeUrl: String,
        episodeTitle: String,
        episodeNumber: Int,
        positionMs: Long,
        durationMs: Long,
        clipLengthMs: Long = DEFAULT_CLIP_LENGTH_MS,
    ): TimestampClip {
        val start = positionMs.coerceAtLeast(0L)
        val knownDuration = durationMs.coerceAtLeast(0L)
        val requestedEnd = start + clipLengthMs.coerceAtLeast(1_000L)
        val end = if (knownDuration > start) {
            minOf(requestedEnd, knownDuration)
        } else {
            requestedEnd
        }
        val clip = TimestampClip(
            id = UUID.randomUUID().toString(),
            seriesUrl = seriesUrl,
            seriesTitle = seriesTitle,
            posterUrl = posterUrl,
            episodeUrl = episodeUrl,
            episodeTitle = episodeTitle,
            episodeNumber = episodeNumber,
            positionMs = start,
            endPositionMs = end,
            durationMs = knownDuration,
            createdAt = System.currentTimeMillis(),
        )
        val clips = loadClips().toMutableList()
        clips.add(0, clip)
        saveClips(clips.take(MAX_CLIPS))
        return clip
    }

    fun removeClip(id: String) {
        saveClips(loadClips().filterNot { it.id == id })
    }

    private fun saveFavorites(favorites: List<FavoriteSeries>) {
        val array = JSONArray()
        for (favorite in favorites.sortedByDescending { it.addedAt }) {
            array.put(
                JSONObject()
                    .put("seriesUrl", favorite.seriesUrl)
                    .put("title", favorite.title)
                    .put("posterUrl", favorite.posterUrl)
                    .put("addedAt", favorite.addedAt)
            )
        }
        preferences.edit().putString(KEY_FAVORITES, array.toString()).apply()
    }

    private fun saveWatched(watched: List<WatchedSeries>) {
        val array = JSONArray()
        for (entry in watched.sortedByDescending { it.watchedAt }) {
            array.put(
                JSONObject()
                    .put("seriesUrl", entry.seriesUrl)
                    .put("title", entry.title)
                    .put("posterUrl", entry.posterUrl)
                    .put("lastEpisodeTitle", entry.lastEpisodeTitle)
                    .put("watchedAt", entry.watchedAt)
            )
        }
        preferences.edit().putString(KEY_WATCHED, array.toString()).apply()
    }

    private fun saveClips(clips: List<TimestampClip>) {
        val array = JSONArray()
        for (clip in clips.sortedByDescending { it.createdAt }) {
            array.put(
                JSONObject()
                    .put("id", clip.id)
                    .put("seriesUrl", clip.seriesUrl)
                    .put("seriesTitle", clip.seriesTitle)
                    .put("posterUrl", clip.posterUrl)
                    .put("episodeUrl", clip.episodeUrl)
                    .put("episodeTitle", clip.episodeTitle)
                    .put("episodeNumber", clip.episodeNumber)
                    .put("positionMs", clip.positionMs)
                    .put("endPositionMs", clip.endPositionMs)
                    .put("durationMs", clip.durationMs)
                    .put("createdAt", clip.createdAt)
            )
        }
        preferences.edit().putString(KEY_CLIPS, array.toString()).apply()
    }

    private fun sameSeries(a: String, b: String): Boolean =
        a.trimEnd('/') == b.trimEnd('/')

    companion object {
        const val DEFAULT_CLIP_LENGTH_MS = 30_000L
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_WATCHED = "watched"
        private const val KEY_CLIPS = "clips"
        private const val MAX_CLIPS = 100
    }
}
