package moe.hanimepp

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/** Builds clean hanime.moe links, shares via Android intents and parses incoming deep links. */
object ShareUtils {
    const val REPO_URL = "https://github.com/Celesth/hanimepp"
    const val AUTHOR_URL = "https://github.com/Celesth"

    fun seriesLink(series: SeriesDetail): String =
        customLinkFor(series.url, fallbackType = "series")

    fun episodeLink(url: String): String =
        customLinkFor(url, fallbackType = "videos")

    fun customLink(type: String, slug: String): String =
        "hanimepp://${if (type == "series") "series" else "videos"}/$slug"

    private fun customLinkFor(rawUrl: String, fallbackType: String): String {
        val clean = rawUrl.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        val slug = clean.substringAfterLast('/')
        val type = when {
            clean.contains("/series/") -> "series"
            clean.contains("/videos/") -> "videos"
            else -> fallbackType
        }
        return if (slug.isNotBlank()) {
            customLink(type, slug)
        } else {
            "https://hanime.moe/"
        }
    }

    fun shareSeries(context: Context, series: SeriesDetail) {
        val title = series.title.ifBlank { "Series" }
        shareText(
            context = context,
            chooserTitle = "Share series",
            subject = title,
            text = "Watch $title on hanimepp: ${seriesLink(series)}",
        )
    }

    fun shareEpisode(context: Context, title: String, url: String) {
        val safeTitle = title.ifBlank { "Episode" }
        shareText(
            context = context,
            chooserTitle = "Share episode",
            subject = safeTitle,
            text = "Watch $safeTitle on hanimepp: ${episodeLink(url)}",
        )
    }

    private fun shareText(
        context: Context,
        chooserTitle: String,
        subject: String,
        text: String,
    ) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(chooser) }
    }

    fun openUrl(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * Recognises shared hanime.moe links as well as our `hanimepp://` custom
     * links so tapping a shared link can open the matching series in the app.
     */
    fun parseIncomingLink(uri: Uri?): MediaCard? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        val parts = uri.path.orEmpty().split('/').filter { it.isNotBlank() }

        val type: String
        val slug: String
        when (scheme) {
            "http", "https" -> {
                if (host != "hanime.moe" && host != "www.hanime.moe") return null
                val pathType = parts.getOrNull(0)?.lowercase(Locale.US)
                if (pathType != "series" && pathType != "videos") return null
                type = pathType
                slug = parts.getOrNull(1)?.lowercase(Locale.US).orEmpty()
            }
            "hanimepp" -> {
                val hostType = when (host) {
                    "series" -> "series"
                    "videos", "video", "episodes", "episode" -> "videos"
                    else -> null
                }
                val pathType = parts.getOrNull(0)?.lowercase(Locale.US)
                type = hostType ?: when (pathType) {
                    "series" -> "series"
                    "videos", "video", "episodes", "episode" -> "videos"
                    else -> return null
                }
                slug = (if (hostType != null) parts.getOrNull(0) else parts.getOrNull(1))
                    ?.lowercase(Locale.US)
                    .orEmpty()
            }
            else -> return null
        }
        if (slug.isBlank()) return null
        return MediaCard(
            url = "https://hanime.moe/$type/$slug",
            title = "",
            posterUrl = "",
            slug = slug,
            isSeries = type == "series",
        )
    }
}
