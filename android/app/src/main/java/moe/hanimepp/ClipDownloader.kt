@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package moe.hanimepp

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Exports a short MP4 clip of a streamed episode using Media3 Transformer. */
object ClipDownloader {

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
        if (tempFile.exists()) {
            tempFile.delete()
        }

        try {
            withContext(Dispatchers.Main) {
                exportClip(
                    context = appContext,
                    streamUrl = streamUrl,
                    referer = stream.embedUrl,
                    startMs = startMs,
                    endMs = endMs,
                    outputFile = tempFile,
                    onProgress = onProgress,
                )
            }
            return withContext(Dispatchers.IO) {
                saveToDownloads(appContext, tempFile, clip)
            }
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    private suspend fun exportClip(
        context: Context,
        streamUrl: String,
        referer: String,
        startMs: Long,
        endMs: Long,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ) = coroutineScope {
        val requestHeaders = NativeBridge.requestHeaders(
            if (referer.isNotBlank()) mapOf("Referer" to referer) else emptyMap()
        )
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(NativeBridge.userAgent)
            .setConnectTimeoutMs(5_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(requestHeaders)
        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
        val bitmapLoader = DataSourceBitmapLoader(context)
        val assetLoaderFactory = DefaultAssetLoaderFactory(
            context,
            DefaultDecoderFactory.Builder(context).build(),
            Clock.DEFAULT,
            mediaSourceFactory,
            bitmapLoader,
        )

        val mediaItem = MediaItem.Builder()
            .setUri(streamUrl)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            )
            .build()

        var transformer: Transformer? = null
        var finished = false
        val progressJob = launch {
            val holder = ProgressHolder()
            while (isActive) {
                val current = transformer
                if (current != null) {
                    if (current.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress.coerceIn(0, 100) / 100f)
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
