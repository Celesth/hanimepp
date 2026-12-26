package moe.hanimepp

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HanimeppColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF121214),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFFB3B3B8),
    outline = Color(0xFF3A3A3C),
)

@Composable
fun HanimeppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HanimeppColors, content = content)
}
