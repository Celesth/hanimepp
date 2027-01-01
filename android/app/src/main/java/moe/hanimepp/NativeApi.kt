package moe.hanimepp

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

class ScrapeException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Kotlin-friendly wrapper around the JNI bridge. Successful JSON responses
 * (home sections, series metadata and search results) are cached on disk so
 * titles and cards don't trigger new requests every time a screen opens.
 */
object NativeApi {
    private const val CACHE_HOME_TTL_MS = 10 * 60 * 1000L
    private const val CACHE_SERIES_TTL_MS = 60 * 60 * 1000L
    private const val CACHE_SEARCH_TTL_MS = 10 * 60 * 1000L
    private const val CACHE_STREAM_TTL_MS = 10 * 60 * 1000L
    private const val CACHE_BROWSE_TTL_MS = 30 * 60 * 1000L
    private const val CACHE_BROWSE_FILTERS_TTL_MS = 6 * 60 * 60 * 1000L

    private lateinit var appContext: Context

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    suspend fun fetchHome(forceRefresh: Boolean = false): HomeFeed = withContext(Dispatchers.IO) {
        val json = cachedJson("home", CACHE_HOME_TTL_MS, forceRefresh) {
            NativeBridge.getHomeJson()
        }
        val sections = mutableListOf<HomeSection>()
        val sectionsJson = json.optJSONArray("sections") ?: JSONArray()
        for (index in 0 until sectionsJson.length()) {
            val section = sectionsJson.optJSONObject(index) ?: continue
            val id = section.text("id")
            val title = section.text("title")
            val isSeries = section.flag("is_series")
            val items = parseCards(section.optJSONArray("items"), isSeries)
            if (items.isNotEmpty()) {
                sections.add(HomeSection(id = id, title = title, items = items))
            }
        }
        if (sections.isEmpty()) {
            val fallback = parseCards(json.optJSONArray("items"), true)
            if (fallback.isNotEmpty()) {
                sections.add(HomeSection("releases", "New Releases", fallback))
            }
        }
        val tags = mutableListOf<HomeTag>()
        val tagsJson = json.optJSONArray("tags") ?: JSONArray()
        for (index in 0 until tagsJson.length()) {
            val item = tagsJson.optJSONObject(index) ?: continue
            val name = item.text("name")
            val slug = item.text("slug")
            if (name.isBlank() || slug.isBlank()) continue
            tags.add(
                HomeTag(
                    name = name,
                    slug = slug,
                    videosCount = item.integer("videos_count"),
                )
            )
        }
        HomeFeed(sections = sections, tags = tags)
    }

    /**
     * Extra discovery rows for Home, backed by the site's browse sorting. They
     * are requested after the main Home feed is already visible and cached
     * independently from the homepage response.
     */
    suspend fun fetchHomeExtraSections(forceRefresh: Boolean = false): List<HomeSection> =
        withContext(Dispatchers.IO) {
            val specs = listOf(
                Triple("views", "most_viewed", "Most Viewed"),
                Triple("likes", "top_rated", "Top Rated"),
            )
            val result = mutableListOf<HomeSection>()
            for ((sort, id, title) in specs) {
                try {
                    val page = fetchBrowsePage(
                        BrowseQuery(sort = sort, page = 1),
                        forceRefresh = forceRefresh,
                    )
                    if (page.videos.isNotEmpty()) {
                        result.add(HomeSection(id = id, title = title, items = page.videos))
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    DebugLog.log("NativeApi", "Optional home section $id failed: ${error.message}")
                }
            }
            result
        }

    suspend fun fetchBrowseFilters(forceRefresh: Boolean = false): BrowseFilters =
        withContext(Dispatchers.IO) {
            val json = cachedJson(
                key = "browse_filters",
                ttlMs = CACHE_BROWSE_FILTERS_TTL_MS,
                forceRefresh = forceRefresh,
            ) {
                NativeBridge.getBrowseFiltersJson()
            }

            val tags = mutableListOf<BrowseTag>()
            val tagsJson = json.optJSONArray("tags") ?: JSONArray()
            for (index in 0 until tagsJson.length()) {
                val item = tagsJson.optJSONObject(index) ?: continue
                val name = item.text("name")
                val slug = item.text("slug")
                if (name.isBlank() || slug.isBlank()) continue
                tags.add(
                    BrowseTag(
                        name = name,
                        slug = slug,
                        imageUrl = item.text("image_url"),
                        description = item.text("description"),
                        videosCount = item.integer("videos_count"),
                    )
                )
            }

            val brands = mutableListOf<BrowseBrand>()
            val brandsJson = json.optJSONArray("brands") ?: JSONArray()
            for (index in 0 until brandsJson.length()) {
                val item = brandsJson.optJSONObject(index) ?: continue
                val name = item.text("name")
                val slug = item.text("slug")
                if (name.isBlank() || slug.isBlank()) continue
                brands.add(
                    BrowseBrand(
                        name = name,
                        slug = slug,
                        logoUrl = item.text("logo_url"),
                        videosCount = item.integer("videos_count"),
                    )
                )
            }

            val years = mutableListOf<Int>()
            val yearsJson = json.optJSONArray("years") ?: JSONArray()
            for (index in 0 until yearsJson.length()) {
                val year = yearsJson.optInt(index, 0)
                if (year > 0) years.add(year)
            }

            BrowseFilters(tags = tags, brands = brands, years = years)
        }

    suspend fun fetchBrowsePage(
        query: BrowseQuery,
        forceRefresh: Boolean = false,
    ): BrowsePage = withContext(Dispatchers.IO) {
        val normalizedPage = query.page.coerceAtLeast(1)
        val url = browseUrl(query.copy(page = normalizedPage))
        val cacheKey = "browse:${query.sort}|${query.tagSlug}|${query.brandSlug}|" +
            "${query.year}|${query.query}|$normalizedPage"
        val json = cachedJson(cacheKey, CACHE_BROWSE_TTL_MS, forceRefresh) {
            NativeBridge.getBrowseJson(url)
        }
        BrowsePage(
            heading = json.text("heading"),
            page = json.integer("page").coerceAtLeast(1),
            lastPage = json.integer("last_page").coerceAtLeast(1),
            total = json.integer("total"),
            nextUrl = json.text("next_url"),
            videos = parseCards(json.optJSONArray("videos"), fallbackSeries = false),
        )
    }

    private fun browseUrl(query: BrowseQuery): String {
        val params = mutableListOf<String>()
        if (query.sort.isNotBlank()) {
            params.add("sort=${encodeParam(query.sort)}")
        }
        if (query.tagSlug.isNotBlank()) {
            params.add("tags=${encodeParam(query.tagSlug)}")
        }
        if (query.brandSlug.isNotBlank()) {
            params.add("brand=${encodeParam(query.brandSlug)}")
        }
        if (query.year > 0) {
            params.add("year=${query.year}")
        }
        if (query.query.isNotBlank()) {
            params.add("q=${encodeParam(query.query)}")
        }
        if (query.page > 1) {
            params.add("page=${query.page}")
        }
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return "https://hanime.moe/browse/videos$suffix"
    }

    private fun encodeParam(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    suspend fun search(query: String, forceRefresh: Boolean = false): List<MediaCard> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext emptyList()
            }
            val json = cachedJson("search:$trimmed", CACHE_SEARCH_TTL_MS, forceRefresh) {
                NativeBridge.getSearchJson(trimmed)
            }
            parseCards(json.optJSONArray("items"), false)
        }

    suspend fun fetchSeries(url: String, forceRefresh: Boolean = false): SeriesDetail =
        withContext(Dispatchers.IO) {
            val json = cachedJson("series:v2:$url", CACHE_SERIES_TTL_MS, forceRefresh) {
                NativeBridge.getSeriesJson(url)
            }
            val series = json.optJSONObject("series")
                ?: throw ScrapeException("ParseFailed", describeError("ParseFailed"))

            val tags = mutableListOf<SeriesTag>()
            val tagsJson = series.optJSONArray("tags") ?: JSONArray()
            for (index in 0 until tagsJson.length()) {
                val tagObject = tagsJson.optJSONObject(index)
                val name = if (tagObject != null) {
                    tagObject.text("name")
                } else {
                    tagsJson.optString(index, "")
                }
                if (name.isBlank()) continue
                val slug = tagObject?.text("slug").orEmpty().ifBlank { slugifyTag(name) }
                if (slug.isBlank()) continue
                tags.add(SeriesTag(name = name, slug = slug))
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
                        thumbnailUrl = item.text("thumbnail_url"),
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
                selectedEpisodeUrl = series.optString("selected_episode_url", ""),
            )
        }

    suspend fun resolveStream(url: String, forceRefresh: Boolean = false): VideoStream =
        withContext(Dispatchers.IO) {
        val json = cachedJson("stream:$url", CACHE_STREAM_TTL_MS, forceRefresh) {
            NativeBridge.resolveStreamJson(url)
        }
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

    /** Removes cached API JSON and image files and clears Coil's memory cache. */
    suspend fun clearCaches(context: Context): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        for (name in listOf("hanimepp-api", "hanimepp-images")) {
            val directory = File(context.cacheDir, name)
            if (directory.exists()) {
                directory.walkBottomUp().forEach { file ->
                    if (file.isFile) {
                        freed += file.length()
                    }
                    file.delete()
                }
            }
        }
        runCatching {
            val loader = coil.Coil.imageLoader(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }.onFailure { error ->
            DebugLog.log("NativeApi", "Image cache clear issue: ${error.message}")
        }
        DebugLog.log("NativeApi", "Cleared cache ($freed bytes removed)")
        freed
    }

    suspend fun refreshCookies(): Int = withContext(Dispatchers.IO) {
        NativeBridge.refreshCookies()
    }

    private fun parseCards(array: JSONArray?, fallbackSeries: Boolean): List<MediaCard> {
        if (array == null) {
            return emptyList()
        }
        val cards = mutableListOf<MediaCard>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val url = item.text("url")
            val title = item.text("title")
            if (url.isBlank() || title.isBlank()) {
                continue
            }
            cards.add(
                MediaCard(
                    url = url,
                    title = title,
                    posterUrl = item.text("poster_url"),
                    slug = item.text("slug"),
                    thumbnailUrl = item.text("thumbnail_url"),
                    brand = item.text("brand"),
                    views = item.text("views"),
                    year = item.text("year"),
                    releaseDate = item.text("release_date"),
                    seriesTitle = item.text("series_title"),
                    episodeNumber = item.integer("episode_number"),
                    episodes = item.integer("episodes"),
                    duration = item.integer("duration"),
                    isSeries = fallbackSeries || item.flag("is_series"),
                )
            )
        }
        return cards
    }

    private fun cachedJson(
        key: String,
        ttlMs: Long,
        forceRefresh: Boolean,
        call: () -> ByteArray,
    ): JSONObject {
        if (!forceRefresh) {
            readCache(key, ttlMs)?.let { cached ->
                try {
                    DebugLog.log("NativeApi", "cache hit $key")
                    return parseResponse(cached)
                } catch (_: Exception) {
                    // Ignore corrupt/expired cache entries and refetch.
                }
            }
        }
        DebugLog.log("NativeApi", "fetching $key")
        val raw = executeRaw(call)
        val json = parseResponse(raw)
        writeCache(key, raw)
        return json
    }

    private fun executeRaw(call: () -> ByteArray): String {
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
        return String(bytes, Charsets.UTF_8)
    }

    private fun parseResponse(raw: String): JSONObject {
        val json = try {
            JSONObject(raw)
        } catch (error: Exception) {
            throw ScrapeException("ParseFailed", "The native backend returned invalid data.", error)
        }
        if (!json.optBoolean("ok", false)) {
            val code = json.optString("error", "Unknown")
            throw ScrapeException(code, describeError(code))
        }
        return json
    }

    private fun cacheDirectory(): File = File(appContext.cacheDir, "hanimepp-api")

    private fun cacheFile(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { byte ->
            String.format(Locale.US, "%02x", byte)
        }
        return File(cacheDirectory(), "$name.json")
    }

    private fun readCache(key: String, ttlMs: Long): String? {
        if (!::appContext.isInitialized) {
            return null
        }
        return try {
            val file = cacheFile(key)
            if (!file.isFile) {
                return null
            }
            val age = System.currentTimeMillis() - file.lastModified()
            if (age < 0L || age > ttlMs) {
                return null
            }
            file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(key: String, raw: String) {
        if (!::appContext.isInitialized) {
            return
        }
        try {
            val directory = cacheDirectory()
            if (!directory.exists()) {
                directory.mkdirs()
            }
            val target = cacheFile(key)
            val temp = File(directory, "${target.name}.tmp")
            temp.writeText(raw, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) {
                    temp.delete()
                }
            }
        } catch (_: Exception) {
            // Caching is best-effort; network results are still returned.
        }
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

    private fun slugifyTag(value: String): String {
        return value.lowercase(Locale.US)
            .trim()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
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
