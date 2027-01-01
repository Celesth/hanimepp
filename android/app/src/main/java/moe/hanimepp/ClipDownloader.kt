@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package moe.hanimepp

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Exports a short MP4 clip of a streamed episode using Media3 Transformer.
 *
 * For HLS streams the media playlist is inspected first. The requested range
 * is expanded to keyframe (segment) boundaries, only the segments in that
 * range are downloaded, and a tiny local VOD playlist is handed to Media3 for
 * remuxing. Non-HLS sources fall back to Media3's normal clipping exporter.
 */
object ClipDownloader {
    private const val MAX_PLAYLIST_BYTES = 8L * 1024L * 1024L
    private const val MAX_SEGMENT_BYTES = 128L * 1024L * 1024L

    private data class ByteRange(val offset: Long, val length: Long)

    private data class HlsSegment(
        val url: String,
        val durationMs: Long,
        val startMs: Long,
        val endMs: Long,
        val prefixTags: List<String> = emptyList(),
        val byteRange: ByteRange? = null,
    )

    private data class HlsMediaPlaylist(
        val url: String,
        val segments: List<HlsSegment>,
    )

    private data class MasterVariant(
        val url: String,
        val height: Int,
        val bandwidth: Int,
    )

    suspend fun downloadClip(
        context: Context,
        clip: TimestampClip,
        onProgress: (Float) -> Unit = {},
    ): String {
        val stream = NativeApi.resolveStream(clip.episodeUrl)
        val streamUrl = stream.variants
            .maxWithOrNull(compareBy<VideoVariant> { it.height }.thenBy { it.bandwidth })
            ?.url
            ?.takeIf { it.isNotBlank() }
            ?: stream.streamUrl
        if (streamUrl.isBlank()) {
            throw IOException("No playable stream URL was found for this clip.")
        }
        val startMs = clip.positionMs.coerceAtLeast(0L)
        val endMs = clip.endPositionMs.coerceAtLeast(startMs + 1_000L)
        val appContext = context.applicationContext
        val tempFile = File(appContext.cacheDir, "clip-${clip.id}.mp4")
        val segmentDir = File(appContext.cacheDir, "clip-${clip.id}-parts")
        if (tempFile.exists()) {
            tempFile.delete()
        }
        if (segmentDir.exists()) {
            segmentDir.deleteRecursively()
        }

        try {
            val headers = requestHeaders(stream.embedUrl)
            val playlist = withContext(Dispatchers.IO) {
                loadHlsPlaylist(streamUrl, headers)
            }

            var exportedLocally = false
            if (playlist != null && playlist.segments.isNotEmpty()) {
                val selected = selectKeyframeRange(playlist.segments, startMs, endMs)
                if (selected.isNotEmpty()) {
                    try {
                        withContext(Dispatchers.IO) {
                            if (!segmentDir.mkdirs() && !segmentDir.isDirectory) {
                                throw IOException("Could not create the clip workspace.")
                            }
                            selected.forEachIndexed { index, segment ->
                                val target = File(segmentDir, "segment_$index.ts")
                                downloadToFile(
                                    url = segment.url,
                                    headers = headers,
                                    range = segment.byteRange,
                                    target = target,
                                    maxBytes = MAX_SEGMENT_BYTES,
                                )
                                notifyProgress(
                                    onProgress,
                                    0.05f + 0.58f * (index + 1) / selected.size,
                                )
                            }
                        }
                        val localPlaylist = File(segmentDir, "clip.m3u8")
                        writeLocalPlaylist(localPlaylist, selected)
                        notifyProgress(onProgress, 0.65f)
                        val localItem = MediaItem.Builder()
                            .setUri(Uri.fromFile(localPlaylist))
                            .build()
                        withContext(Dispatchers.Main) {
                            exportMediaItem(
                                context = appContext,
                                mediaItem = localItem,
                                outputFile = tempFile,
                                onProgress = onProgress,
                                progressStart = 0.65f,
                                progressEnd = 1f,
                                headers = headers,
                            )
                        }
                        exportedLocally = tempFile.isFile && tempFile.length() > 0L
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        DebugLog.log(
                            "ClipDownloader",
                            "Local HLS export failed, falling back to Media3 clipping: ${error.message}",
                        )
                    }
                }
            }

            if (!exportedLocally) {
                if (tempFile.exists()) tempFile.delete()
                val remoteItem = MediaItem.Builder()
                    .setUri(streamUrl)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(startMs)
                            .setEndPositionMs(endMs)
                            .setStartsAtKeyFrame(true)
                            .build()
                    )
                    .build()
                withContext(Dispatchers.Main) {
                    exportMediaItem(
                        context = appContext,
                        mediaItem = remoteItem,
                        outputFile = tempFile,
                        onProgress = onProgress,
                        progressStart = 0f,
                        progressEnd = 1f,
                        headers = headers,
                    )
                }
            }

            return withContext(Dispatchers.IO) {
                saveToDownloads(appContext, tempFile, clip)
            }
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            if (segmentDir.exists()) {
                segmentDir.deleteRecursively()
            }
        }
    }

    private fun requestHeaders(referer: String): Map<String, String> =
        NativeBridge.requestHeaders(
            if (referer.isNotBlank()) mapOf("Referer" to referer) else emptyMap()
        )

    private suspend fun notifyProgress(onProgress: (Float) -> Unit, value: Float) {
        withContext(Dispatchers.Main.immediate) {
            onProgress(value.coerceIn(0f, 1f))
        }
    }

    /**
     * Parses the master/media playlist, choosing the best variant. Returns
     * null for non-HLS sources or encrypted/unsupported playlists so callers
     * can use the remote clipping fallback.
     */
    private fun loadHlsPlaylist(
        startUrl: String,
        headers: Map<String, String>,
    ): HlsMediaPlaylist? {
        var currentUrl = startUrl
        for (depth in 0 until 4) {
            val text = runCatching {
                fetchText(currentUrl, headers)
            }.getOrNull() ?: return null
            if (text.contains("#EXT-X-STREAM-INF")) {
                val variants = parseMasterVariants(text, currentUrl)
                val best = variants.maxWithOrNull(
                    compareBy<MasterVariant> { it.height }.thenBy { it.bandwidth }
                ) ?: return null
                currentUrl = best.url
                continue
            }
            if (!text.contains("#EXTINF")) {
                return null
            }
            val segments = parseMediaPlaylist(text, currentUrl) ?: return null
            return HlsMediaPlaylist(currentUrl, segments)
        }
        return null
    }

    private fun parseMasterVariants(text: String, baseUrl: String): List<MasterVariant> {
        val variants = mutableListOf<MasterVariant>()
        var pendingHeight = 0
        var pendingBandwidth = 0
        var pendingStreamInf = false
        val resolutionRegex = Regex("""RESOLUTION=(\d+)x(\d+)""")
        val bandwidthRegex = Regex("""BANDWIDTH=(\d+)""")

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                pendingStreamInf = true
                pendingHeight = resolutionRegex.find(line)?.groupValues?.getOrNull(2)
                    ?.toIntOrNull() ?: 0
                pendingBandwidth = bandwidthRegex.find(line)?.groupValues?.getOrNull(1)
                    ?.toIntOrNull() ?: 0
            } else if (!line.startsWith("#") && pendingStreamInf) {
                val url = resolveUri(baseUrl, line) ?: return emptyList()
                variants.add(MasterVariant(url, pendingHeight, pendingBandwidth))
                pendingStreamInf = false
                pendingHeight = 0
                pendingBandwidth = 0
            }
        }
        return variants
    }

    private fun parseMediaPlaylist(text: String, playlistUrl: String): List<HlsSegment>? {
        val segments = mutableListOf<HlsSegment>()
        var pendingDurationMs: Long? = null
        var pendingByteLength: Long? = null
        var pendingByteOffset: Long? = null
        var lastByteEnd = 0L
        var cumulativeMs = 0L
        var pendingDiscontinuity = false

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXTINF:") -> {
                        val value = line.removePrefix("#EXTINF:")
                            .substringBefore(',').trim().toDoubleOrNull()
                        pendingDurationMs = ((value ?: return null) * 1000.0)
                            .roundToLong()
                            .coerceAtLeast(1L)
                    }
                    line.startsWith("#EXT-X-BYTERANGE:") -> {
                        val raw = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                        val lengthPart = raw.substringBefore('@').toLongOrNull() ?: return null
                        val offsetPart = raw.substringAfter('@', "").toLongOrNull()
                        pendingByteLength = lengthPart
                        pendingByteOffset = offsetPart
                    }
                    line.startsWith("#EXT-X-KEY:") -> {
                        val method = Regex("""METHOD=([^,\s]+)""")
                            .find(line)?.groupValues?.getOrNull(1)
                            ?.uppercase(Locale.US)
                        if (!method.isNullOrBlank() && method != "NONE") {
                            // Encrypted playlists are left to Media3's HLS loader.
                            return null
                        }
                    }
                    line.startsWith("#EXT-X-MAP:") -> {
                        // fMP4 init segments are uncommon on this site; let
                        // Media3 handle those streams directly from remote.
                        return null
                    }
                    line.startsWith("#EXT-X-DISCONTINUITY") -> {
                        pendingDiscontinuity = true
                    }
                }
                continue
            }

            val duration = pendingDurationMs ?: return null
            val url = resolveUri(playlistUrl, line) ?: return null
            val range = pendingByteLength?.let { length ->
                if (length <= 0L) return null
                val offset = pendingByteOffset ?: lastByteEnd
                lastByteEnd = offset + length
                ByteRange(offset, length)
            }
            val start = cumulativeMs
            cumulativeMs += duration
            val tags = if (pendingDiscontinuity) {
                listOf("#EXT-X-DISCONTINUITY")
            } else {
                emptyList()
            }
            segments.add(
                HlsSegment(
                    url = url,
                    durationMs = duration,
                    startMs = start,
                    endMs = cumulativeMs,
                    prefixTags = tags,
                    byteRange = range,
                )
            )
            pendingDurationMs = null
            pendingByteLength = null
            pendingByteOffset = null
            pendingDiscontinuity = false
        }
        return segments.ifEmpty { null }
    }

    /**
     * Segments start at keyframes. Snap the start down to the keyframe at or
     * before the chosen position and the end up to the next keyframe so the
     * exported clip is keyframe-aligned and only needed segments are fetched.
     */
    private fun selectKeyframeRange(
        segments: List<HlsSegment>,
        startMs: Long,
        endMs: Long,
    ): List<HlsSegment> {
        val start = startMs.coerceAtLeast(0L)
        val end = endMs.coerceAtLeast(start + 1_000L)
        val startIndex = segments.indexOfLast { it.startMs <= start }
            .let { if (it < 0) 0 else it }
        val requestedEndIndex = segments.indexOfFirst { it.endMs >= end }
        val endExclusive = (if (requestedEndIndex < 0) segments.size else requestedEndIndex + 1)
            .coerceAtLeast(startIndex + 1)
            .coerceAtMost(segments.size)
        return segments.subList(startIndex, endExclusive)
    }

    private fun writeLocalPlaylist(file: File, segments: List<HlsSegment>) {
        val maxDurationMs = segments.maxOf { it.durationMs }
        val targetDuration = max(1, ceil(maxDurationMs / 1000.0).toInt())
        val lines = mutableListOf(
            "#EXTM3U",
            "#EXT-X-VERSION:6",
            "#EXT-X-TARGETDURATION:$targetDuration",
            "#EXT-X-MEDIA-SEQUENCE:0",
            "#EXT-X-PLAYLIST-TYPE:VOD",
            "#EXT-X-INDEPENDENT-SEGMENTS",
        )
        segments.forEachIndexed { index, segment ->
            if (index > 0) {
                segment.prefixTags.forEach { tag -> lines.add(tag) }
            }
            lines.add("#EXTINF:${formatPlaylistSeconds(segment.durationMs)},")
            lines.add(Uri.fromFile(File(file.parentFile, "segment_$index.ts")).toString())
        }
        lines.add("#EXT-X-ENDLIST")
        file.writeText(lines.joinToString("\n"), Charsets.UTF_8)
    }

    private fun formatPlaylistSeconds(durationMs: Long): String =
        String.format(Locale.US, "%.6f", durationMs / 1000.0)

    private fun resolveUri(baseUrl: String, reference: String): String? = try {
        URI(baseUrl).resolve(reference.trim()).toString()
    } catch (_: Exception) {
        try {
            URL(URL(baseUrl), reference.trim()).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val bytes = fetchBytes(url, headers, null, MAX_PLAYLIST_BYTES)
        return String(bytes, Charsets.UTF_8)
    }

    private fun fetchBytes(
        url: String,
        headers: Map<String, String>,
        range: ByteRange?,
        maxBytes: Long,
    ): ByteArray {
        val connection = openConnection(url, headers, range)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code while reading $url")
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) {
                throw IOException("Response from $url was too large.")
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream(
                    if (declared in 1L..Int.MAX_VALUE.toLong()) declared.toInt() else 16 * 1024
                )
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IOException("Response from $url exceeded the size limit.")
                    }
                    output.write(buffer, 0, read)
                }
                return output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadToFile(
        url: String,
        headers: Map<String, String>,
        range: ByteRange?,
        target: File,
        maxBytes: Long,
    ) {
        val connection = openConnection(url, headers, range)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code while downloading clip segment.")
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) {
                throw IOException("Clip segment was too large.")
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            throw IOException("Clip segment exceeded the size limit.")
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(
        url: String,
        headers: Map<String, String>,
        range: ByteRange?,
    ): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept-Encoding", "identity")
        for ((name, value) in headers) {
            if (name.equals("Accept-Encoding", ignoreCase = true)) continue
            connection.setRequestProperty(name, value)
        }
        if (range != null) {
            val end = range.offset + range.length - 1
            connection.setRequestProperty("Range", "bytes=${range.offset}-$end")
        }
        val cookies = CookieManager.getInstance().getCookie(url)
        if (!cookies.isNullOrBlank()) {
            connection.setRequestProperty("Cookie", cookies)
        }
        return connection
    }

    private suspend fun exportMediaItem(
        context: Context,
        mediaItem: MediaItem,
        outputFile: File,
        onProgress: (Float) -> Unit,
        progressStart: Float,
        progressEnd: Float,
        headers: Map<String, String>,
    ) = coroutineScope {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(NativeBridge.userAgent)
            .setConnectTimeoutMs(5_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val sourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(sourceFactory)
        val bitmapLoader = DataSourceBitmapLoader(context)
        val assetLoaderFactory = DefaultAssetLoaderFactory(
            context,
            DefaultDecoderFactory.Builder(context).build(),
            Clock.DEFAULT,
            mediaSourceFactory,
            bitmapLoader,
        )

        var transformer: Transformer? = null
        var finished = false
        val progressJob = launch {
            val holder = ProgressHolder()
            while (isActive) {
                val current = transformer
                if (current != null) {
                    if (current.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val fraction = holder.progress.coerceIn(0, 100) / 100f
                        onProgress(
                            (progressStart + (progressEnd - progressStart) * fraction)
                                .coerceIn(0f, 1f)
                        )
                    }
                }
                delay(250L)
            }
        }

        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                val activeTransformer = Transformer.Builder(context)
                    .setAssetLoaderFactory(assetLoaderFactory)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult,
                        ) {
                            finished = true
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            finished = true
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    IOException(exportException.message ?: "Clip export failed.")
                                )
                            }
                        }
                    })
                    .build()
                transformer = activeTransformer
                continuation.invokeOnCancellation {
                    finished = true
                    runCatching { activeTransformer.cancel() }
                }
                try {
                    activeTransformer.start(mediaItem, outputFile.absolutePath)
                } catch (error: Exception) {
                    finished = true
                    if (continuation.isActive) {
                        continuation.resumeWithException(error)
                    }
                }
            }
        } finally {
            progressJob.cancel()
            if (!finished) {
                runCatching { transformer?.cancel() }
            }
        }
    }

    private fun saveToDownloads(
        context: Context,
        tempFile: File,
        clip: TimestampClip,
    ): String {
        if (!tempFile.isFile || tempFile.length() <= 0L) {
            throw IOException("The exported clip file is empty.")
        }
        val series = safeName(clip.seriesTitle).ifBlank { "hanimepp" }
        val episode = safeName(clip.episodeTitle).ifBlank { "episode" }
        val stamp = formatTime(clip.positionMs).replace(':', 'm')
        val displayName = "${series}_${episode}_${stamp}.mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/hanimepp",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val uri = resolver.insert(collection, values)
                ?: throw IOException("Could not create a Downloads entry.")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    tempFile.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IOException("Could not open the Downloads entry for writing.")
                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } catch (error: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw error
            }
            return "Downloads/hanimepp/$displayName"
        }

        val directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "movies")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the clips directory.")
        }
        val target = File(directory, displayName)
        tempFile.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(target.absolutePath),
            arrayOf("video/mp4"),
            null,
        )
        return target.absolutePath
    }

    private fun safeName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.', '-')
            .take(48)
}
