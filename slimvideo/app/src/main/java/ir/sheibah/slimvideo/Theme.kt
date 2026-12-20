package ir.sheibah.slimvideo

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private val Light = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFEA),
    onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF4A6360),
    secondaryContainer = Color(0xFFDDE8E6),
    onSecondaryContainer = Color(0xFF16201E),
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF16201E),
    surface = Color.White,
    onSurface = Color(0xFF16201E),
    surfaceVariant = Color(0xFFE4EBE9),
    onSurfaceVariant = Color(0xFF53605E),
    outline = Color(0xFF8A9795),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF5FD4C8),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF0B3B37),
    onPrimaryContainer = Color(0xFFBDF2EB),
    secondary = Color(0xFFB0CCC8),
    secondaryContainer = Color(0xFF2A3B39),
    onSecondaryContainer = Color(0xFFDDE8E6),
    background = Color(0xFF0E1413),
    onBackground = Color(0xFFE1EAE8),
    surface = Color(0xFF151C1B),
    onSurface = Color(0xFFE1EAE8),
    surfaceVariant = Color(0xFF232C2B),
    onSurfaceVariant = Color(0xFFA5B3B0),
    outline = Color(0xFF6F7C7A),
    error = Color(0xFFF2B8B5),
)

@Composable
fun SlimTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = if (isSystemInDarkTheme()) Dark else Light,
            content = content,
        )
    }
}
