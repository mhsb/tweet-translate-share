package ir.sheibah.slimvideo

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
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
    background = Color(0xFFF3F7F6),
    onBackground = Color(0xFF16201E),
    surface = Color.White,
    onSurface = Color(0xFF16201E),
    surfaceVariant = Color(0xFFE4EBE9),
    onSurfaceVariant = Color(0xFF53605E),
    outline = Color(0xFF8A9795),
    outlineVariant = Color(0xFFCAD5D3),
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
    outlineVariant = Color(0xFF384341),
    error = Color(0xFFF2B8B5),
)

/**
 * رنگ‌های معنایی:
 * سبز = صرفه‌جویی و نسخه‌ی فشرده، نارنجی/قرمز = حجم فعلی (اصل)، کهربایی = صرفه‌جویی کمتر،
 * آبی = Full HD، بنفش = 2K/4K.
 */
@Immutable
class Sem(
    val goodFg: Color, val goodBg: Color,
    val warnFg: Color, val warnBg: Color,
    val badFg: Color, val badBg: Color,
    val blueFg: Color, val blueBg: Color,
    val purpleFg: Color, val purpleBg: Color,
    val heroA: Color, val heroB: Color,
)

private val LightSem = Sem(
    goodFg = Color(0xFF146C43), goodBg = Color(0xFFD6F3E3),
    warnFg = Color(0xFF8A5A00), warnBg = Color(0xFFFFE9BD),
    badFg = Color(0xFFB3402A), badBg = Color(0xFFFFDDD5),
    blueFg = Color(0xFF1D5FBF), blueBg = Color(0xFFDCE8FF),
    purpleFg = Color(0xFF6B3FB5), purpleBg = Color(0xFFEADFFF),
    heroA = Color(0xFF0F766E), heroB = Color(0xFF1F9D63),
)

private val DarkSem = Sem(
    goodFg = Color(0xFF7FDDAA), goodBg = Color(0xFF0F3A27),
    warnFg = Color(0xFFFFCB6B), warnBg = Color(0xFF42310A),
    badFg = Color(0xFFFF9C85), badBg = Color(0xFF4A1F16),
    blueFg = Color(0xFF9DC3FF), blueBg = Color(0xFF14305A),
    purpleFg = Color(0xFFCBB0FF), purpleBg = Color(0xFF2E1F52),
    heroA = Color(0xFF0B4A45), heroB = Color(0xFF14583F),
)

val LocalSem = staticCompositionLocalOf { LightSem }

@Composable
fun SlimTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalSem provides (if (dark) DarkSem else LightSem),
    ) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            content = content,
        )
    }
}
