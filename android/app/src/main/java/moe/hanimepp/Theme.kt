package moe.hanimepp

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

val SfProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.Normal),
    Font(R.font.sf_pro_display_medium, FontWeight.Medium),
    Font(R.font.sf_pro_display_semibold, FontWeight.SemiBold),
    Font(R.font.sf_pro_display_bold, FontWeight.Bold),
)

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

private val HanimeppTypography: Typography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = SfProDisplay),
        displayMedium = base.displayMedium.copy(fontFamily = SfProDisplay),
        displaySmall = base.displaySmall.copy(fontFamily = SfProDisplay),
        headlineLarge = base.headlineLarge.copy(fontFamily = SfProDisplay),
        headlineMedium = base.headlineMedium.copy(fontFamily = SfProDisplay),
        headlineSmall = base.headlineSmall.copy(fontFamily = SfProDisplay),
        titleLarge = base.titleLarge.copy(fontFamily = SfProDisplay),
        titleMedium = base.titleMedium.copy(fontFamily = SfProDisplay),
        titleSmall = base.titleSmall.copy(fontFamily = SfProDisplay),
        bodyLarge = base.bodyLarge.copy(fontFamily = SfProDisplay),
        bodyMedium = base.bodyMedium.copy(fontFamily = SfProDisplay),
        bodySmall = base.bodySmall.copy(fontFamily = SfProDisplay),
        labelLarge = base.labelLarge.copy(fontFamily = SfProDisplay),
        labelMedium = base.labelMedium.copy(fontFamily = SfProDisplay),
        labelSmall = base.labelSmall.copy(fontFamily = SfProDisplay),
    )
}

@Composable
fun HanimeppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HanimeppColors,
        typography = HanimeppTypography,
        content = content,
    )
}
