package moe.hanimepp

import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * JNI entry points into the shared C++ core, plus the small HTTP transport the
 * core uses on Android. The transport mirrors the Linux client's safeguards:
 * serialized requests spaced by 1.5s, bounded retries with backoff, Retry-After
 * support, timeouts, and an 8 MiB response cap.
 */
object NativeBridge {
    private const val TAG = "NativeBridge"
    private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
    private const val MIN_REQUEST_INTERVAL_MS = 1500L
    private const val MAX_ATTEMPTS = 3
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val BASE_RETRY_DELAY_MS = 2_000L
    private const val MAX_RETRY_DELAY_MS = 30_000L

    val userAgent: String = "Mozilla/5.0 (compatible; hanimepp/${BuildConfig.VERSION_NAME})"

    private val requestLock = Any()
    private var nextRequestSlotMs = 0L

    init {
        System.loadLibrary("hanimepp_native")
    }

    external fun getHomeJson(): ByteArray
    external fun getSearchJson(query: String): ByteArray
    external fun getSeriesJson(url: String): ByteArray
    external fun resolveStreamJson(url: String): ByteArray

    @JvmStatic
    fun httpGet(url: String, accept: String, referer: String): ByteArray? {
        return synchronized(requestLock) {
            httpGetLocked(url, accept, referer)
        }
    }

    private fun httpGetLocked(url: String, accept: String, referer: String): ByteArray? {
        var attempt = 1
        while (attempt <= MAX_ATTEMPTS) {
            if (!awaitRequestSlot()) {
                return null
            }

            val connection = try {
                URL(url).openConnection() as HttpURLConnection
            } catch (error: Exception) {
                Log.w(TAG, "Invalid URL: $url", error)
                return null
            }

            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (referer.isNotEmpty()) {
                    connection.setRequestProperty("Referer", referer)
                }

                val code = connection.responseCode
                if (code in 200..299) {
                    val declaredLength = connection.contentLengthLong
                    if (declaredLength > MAX_RESPONSE_BYTES) {
                        Log.w(TAG, "Response too large ($declaredLength bytes): $url")
                        return null
                    }
                    connection.inputStream.use { stream ->
                        val output = ByteArrayOutputStream(
                            if (declaredLength > 0) declaredLength.toInt() else 16 * 1024
                        )
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) {
                                break
                            }
                            total += read
                            if (total > MAX_RESPONSE_BYTES) {
                                Log.w(TAG, "Response exceeded ${MAX_RESPONSE_BYTES} bytes: $url")
                                return null
                            }
                            output.write(buffer, 0, read)
                        }
                        return output.toByteArray()
                    }
                }

                val retryable = code == 408 || code == 425 || code == 429 || code in 500..599
                if (retryable && attempt < MAX_ATTEMPTS) {
                    val delay = retryDelayMs(connection.getHeaderField("Retry-After"), attempt)
                    Log.d(TAG, "HTTP $code for $url; retrying in ${delay}ms")
                    if (!sleepQuietly(delay)) {
                        return null
                    }
                    attempt++
                    continue
                }

                Log.w(TAG, "HTTP $code for $url")
                return null
            } catch (error: IOException) {
                if (attempt < MAX_ATTEMPTS) {
                    val delay = retryDelayMs(null, attempt)
                    Log.d(TAG, "Fetch failed for $url; retrying in ${delay}ms", error)
                    if (!sleepQuietly(delay)) {
                        return null
                    }
                    attempt++
                    continue
                }
                Log.w(TAG, "Fetch failed for $url", error)
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun awaitRequestSlot(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < nextRequestSlotMs) {
            if (!sleepQuietly(nextRequestSlotMs - now)) {
                return false
            }
        }
        nextRequestSlotMs = SystemClock.elapsedRealtime() + MIN_REQUEST_INTERVAL_MS
        return true
    }

    private fun retryDelayMs(retryAfter: String?, attempt: Int): Long {
        val parsed = parseRetryAfterMs(retryAfter)
        val delay = parsed ?: (BASE_RETRY_DELAY_MS shl (attempt - 1))
        return delay.coerceIn(0L, MAX_RETRY_DELAY_MS)
    }

    private fun parseRetryAfterMs(value: String?): Long? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) {
            return null
        }
        text.toLongOrNull()?.let { seconds ->
            if (seconds > 0) {
                return (seconds * 1000L).coerceAtMost(MAX_RETRY_DELAY_MS)
            }
        }

        val formats = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy",
        )
        for (pattern in formats) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US)
                parser.timeZone = TimeZone.getTimeZone("GMT")
                val date = parser.parse(text) ?: continue
                val delta = date.time - System.currentTimeMillis()
                if (delta > 0) {
                    return delta.coerceAtMost(MAX_RETRY_DELAY_MS)
                }
            } catch (_: Exception) {
                // Try the next HTTP-date format.
            }
        }
        return null
    }

    private fun sleepQuietly(ms: Long): Boolean {
        if (ms <= 0) {
            return true
        }
        return try {
            Thread.sleep(ms)
            true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }
}
