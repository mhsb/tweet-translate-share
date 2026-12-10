package ir.sheibah.tweettranslateshare.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F6BFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE6FF),
    onPrimaryContainer = Color(0xFF0A2A7A),
    secondary = Color(0xFF7C5CFF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E0FF),
    onSecondaryContainer = Color(0xFF2A1A73),
    tertiary = Color(0xFF12B5A6),
    onTertiary = Color.White,
    background = Color(0xFFF4F6FB),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE9EDF7),
    onSurfaceVariant = Color(0xFF475069),
    outline = Color(0xFFB8C0D4),
    outlineVariant = Color(0xFFDDE2EE),
    error = Color(0xFFD92D4A),
    onError = Color.White,
    errorContainer = Color(0xFFFFE1E6),
    onErrorContainer = Color(0xFF7A0A1E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7EA2FF),
    onPrimary = Color(0xFF06185A),
    primaryContainer = Color(0xFF1B3A8F),
    onPrimaryContainer = Color(0xFFDDE6FF),
    secondary = Color(0xFFB7A4FF),
    onSecondary = Color(0xFF2A1A73),
    secondaryContainer = Color(0xFF3F2F8F),
    onSecondaryContainer = Color(0xFFE8E0FF),
    tertiary = Color(0xFF4FD8C9),
    onTertiary = Color(0xFF00332E),
    background = Color(0xFF0A0F1F),
    onBackground = Color(0xFFE7EAF4),
    surface = Color(0xFF131A2C),
    onSurface = Color(0xFFE7EAF4),
    surfaceVariant = Color(0xFF1D2640),
    onSurfaceVariant = Color(0xFFA9B2CC),
    outline = Color(0xFF55607F),
    outlineVariant = Color(0xFF2A3452),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF50000F),
    errorContainer = Color(0xFF5A1626),
    onErrorContainer = Color(0xFFFFDAE0),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val base = Typography()

// Slightly taller lines and heavier titles read better for Persian text.
private val AppTypography = Typography(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(lineHeight = 28.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 24.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

@Composable
fun TweetShareTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}
