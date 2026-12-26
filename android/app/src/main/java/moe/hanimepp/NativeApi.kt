package moe.hanimepp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ScrapeException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Kotlin-friendly wrapper around the native JNI bridge. */
object NativeApi {
    suspend fun fetchNewReleases(): List<SeriesCard> = withContext(Dispatchers.IO) {
        val json = execute { NativeBridge.getHomeJson() }
        val items = json.optJSONArray("items") ?: JSONArray()
        buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                add(
                    SeriesCard(
                        url = item.text("url"),
                        title = item.text("title"),
                        posterUrl = item.text("poster_url"),
                    )
                )
            }
        }
    }

    suspend fun fetchSeries(url: String): SeriesDetail = withContext(Dispatchers.IO) {
        val json = execute { NativeBridge.getSeriesJson(url) }
        val series = json.optJSONObject("series")
            ?: throw ScrapeException("ParseFailed", describeError("ParseFailed"))

        val tags = mutableListOf<String>()
        val tagsJson = series.optJSONArray("tags") ?: JSONArray()
        for (index in 0 until tagsJson.length()) {
            val tag = tagsJson.optString(index, "")
            if (tag.isNotBlank()) {
                tags.add(tag)
            }
        }

        val episodes = mutableListOf<Episode>()
        val episodesJson = series.optJSONArray("episodes") ?: JSONArray()
        for (index in 0 until episodesJson.length()) {
            val item = episodesJson.optJSONObject(index) ?: continue
            episodes.add(
                Episode(
                    url = item.text("url"),
                    title = item.text("title"),
                    posterUrl = item.text("poster_url"),
                    number = item.integer("number"),
                )
            )
        }

        SeriesDetail(
            url = series.text("url"),
            title = series.text("title"),
            coverUrl = series.text("cover_url"),
            synopsis = series.text("synopsis"),
            year = series.text("year"),
            status = series.text("status"),
            brand = series.text("brand"),
            views = series.text("views"),
            tags = tags,
            episodes = episodes,
        )
    }

    suspend fun resolveStream(url: String): VideoStream = withContext(Dispatchers.IO) {
        val json = execute { NativeBridge.resolveStreamJson(url) }
        val stream = json.optJSONObject("stream")
            ?: throw ScrapeException("ParseFailed", describeError("ParseFailed"))

        val subtitles = mutableListOf<SubtitleTrack>()
        val subtitlesJson = stream.optJSONArray("subtitles") ?: JSONArray()
        for (index in 0 until subtitlesJson.length()) {
            val item = subtitlesJson.optJSONObject(index) ?: continue
            val subtitleUrl = item.text("url")
            if (subtitleUrl.isBlank()) {
                continue
            }
            subtitles.add(
                SubtitleTrack(
                    language = item.text("language"),
                    label = item.text("label"),
                    url = subtitleUrl,
                    isDefault = item.flag("is_default"),
                )
            )
        }

        val variants = mutableListOf<VideoVariant>()
        val variantsJson = stream.optJSONArray("variants") ?: JSONArray()
        for (index in 0 until variantsJson.length()) {
            val item = variantsJson.optJSONObject(index) ?: continue
            val variantUrl = item.text("url")
            if (variantUrl.isBlank()) {
                continue
            }
            variants.add(
                VideoVariant(
                    resolution = item.text("resolution"),
                    width = item.integer("width"),
                    height = item.integer("height"),
                    bandwidth = item.integer("bandwidth"),
                    url = variantUrl,
                )
            )
        }

        VideoStream(
            pageUrl = stream.text("page_url"),
            embedUrl = stream.text("embed_url"),
            streamUrl = stream.text("stream_url"),
            posterUrl = stream.text("poster_url"),
            subtitles = subtitles,
            variants = variants.sortedWith(compareBy<VideoVariant> { it.height }.thenBy { it.bandwidth }),
        )
    }

    private fun execute(call: () -> ByteArray): JSONObject {
        val bytes = try {
            call()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw ScrapeException(
                code = "NativeError",
                message = "The native backend could not be loaded. ${error.message.orEmpty()}".trim(),
                cause = error,
            )
        }

        val json = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (error: Exception) {
            throw ScrapeException("ParseFailed", "The native backend returned invalid data.", error)
        }

        if (!json.optBoolean("ok", false)) {
            val code = json.optString("error", "Unknown")
            throw ScrapeException(code, describeError(code))
        }
        return json
    }

    private fun describeError(code: String): String = when (code) {
        "FetchFailed" -> "Network request failed. Check your connection and try again."
        "HttpStatus" -> "The site returned an unexpected response."
        "ParseFailed" -> "Could not read the page layout from hanime.moe."
        "XPathInitFailed" -> "Could not initialise the page parser."
        "ResponseTooLarge" -> "The response was larger than the 8 MiB limit."
        "PlaybackFailed" -> "Could not start playback."
        "ImageFailed" -> "Could not decode the image."
        else -> "Request failed ($code)."
    }

    private fun JSONObject.text(key: String): String {
        if (!has(key) || isNull(key)) {
            return ""
        }
        return optString(key, "")
    }

    private fun JSONObject.integer(key: String): Int {
        if (!has(key) || isNull(key)) {
            return 0
        }
        return optInt(key, 0)
    }

    private fun JSONObject.flag(key: String): Boolean {
        if (!has(key) || isNull(key)) {
            return false
        }
        return optBoolean(key, false)
    }
}
