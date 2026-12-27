package moe.hanimepp

import android.content.Context

enum class SubtitleEdgeStyle(val label: String) {
    Outline("Outline"),
    Shadow("Shadow"),
    None("None"),
}

data class SubtitleColorOption(
    val label: String,
    val color: Int,
)

val subtitleColorOptions = listOf(
    SubtitleColorOption("White", 0xFFFFFFFF.toInt()),
    SubtitleColorOption("Yellow", 0xFFFFEB3B.toInt()),
    SubtitleColorOption("Cyan", 0xFF4DD0E1.toInt()),
    SubtitleColorOption("Green", 0xFF69F0AE.toInt()),
    SubtitleColorOption("Pink", 0xFFFF80AB.toInt()),
)

/** User-adjustable subtitle rendering properties shared by Settings and Player. */
data class SubtitleSettings(
    val textSizeSp: Float = 22f,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val backgroundOpacity: Float = 0.55f,
    val edgeStyle: SubtitleEdgeStyle = SubtitleEdgeStyle.Outline,
    val bottomPaddingFraction: Float = 0.12f,
) {
    val backgroundColor: Int
        get() {
            val alpha = (backgroundOpacity.coerceIn(0f, 1f) * 255f).toInt()
            return (alpha shl 24) or 0x000000
        }
}

class SubtitleSettingsStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("hanimepp_preferences", Context.MODE_PRIVATE)

    fun load(): SubtitleSettings {
        val edgeName = preferences.getString(KEY_EDGE, SubtitleEdgeStyle.Outline.name)
            ?: SubtitleEdgeStyle.Outline.name
        val edge = SubtitleEdgeStyle.entries.firstOrNull { it.name == edgeName }
            ?: SubtitleEdgeStyle.Outline
        return SubtitleSettings(
            textSizeSp = preferences.getFloat(KEY_SIZE, 22f).coerceIn(12f, 44f),
            textColor = preferences.getInt(KEY_COLOR, 0xFFFFFFFF.toInt()),
            backgroundOpacity = preferences.getFloat(KEY_BACKGROUND, 0.55f).coerceIn(0f, 1f),
            edgeStyle = edge,
            bottomPaddingFraction = preferences.getFloat(KEY_BOTTOM, 0.12f).coerceIn(0f, 0.4f),
        )
    }

    fun save(settings: SubtitleSettings) {
        preferences.edit()
            .putFloat(KEY_SIZE, settings.textSizeSp.coerceIn(12f, 44f))
            .putInt(KEY_COLOR, settings.textColor)
            .putFloat(KEY_BACKGROUND, settings.backgroundOpacity.coerceIn(0f, 1f))
            .putString(KEY_EDGE, settings.edgeStyle.name)
            .putFloat(KEY_BOTTOM, settings.bottomPaddingFraction.coerceIn(0f, 0.4f))
            .apply()
    }

    private companion object {
        const val KEY_SIZE = "subtitle_size_sp"
        const val KEY_COLOR = "subtitle_color"
        const val KEY_BACKGROUND = "subtitle_background_opacity"
        const val KEY_EDGE = "subtitle_edge_style"
        const val KEY_BOTTOM = "subtitle_bottom_padding"
    }
}
