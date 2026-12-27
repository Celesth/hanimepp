package moe.hanimepp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** User supplied HTTP headers, stored as raw `Name: Value` lines. */
class CustomHeadersStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("hanimepp_preferences", Context.MODE_PRIVATE)

    fun loadText(): String = preferences.getString(KEY_HEADERS, "") ?: ""

    fun saveText(text: String) {
        preferences.edit().putString(KEY_HEADERS, text).apply()
    }

    fun loadMap(): Map<String, String> = parse(loadText())

    companion object {
        private const val KEY_HEADERS = "custom_headers"

        fun parse(text: String): Map<String, String> {
            val headers = linkedMapOf<String, String>()
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val name = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    headers[name] = value
                }
            }
            return headers
        }
    }
}

/** Small in-memory ring buffer surfaced by the debug log viewer in Settings. */
object DebugLog {
    @Volatile
    var enabled: Boolean = false

    private val lines = ArrayDeque<String>()
    var version by mutableStateOf(0)
        private set

    @Synchronized
    fun log(tag: String, message: String) {
        if (!enabled) return
        val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
            .format(java.util.Date())
        lines.addLast("$time [$tag] $message")
        while (lines.size > MAX_LINES) {
            lines.removeFirst()
        }
        version++
    }

    @Synchronized
    fun snapshot(): String = if (lines.isEmpty()) {
        "(no log lines yet)"
    } else {
        lines.joinToString("\n")
    }

    @Synchronized
    fun clear() {
        lines.clear()
        version++
    }

    private const val MAX_LINES = 400
}
