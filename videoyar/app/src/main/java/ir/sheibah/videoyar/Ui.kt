package ir.sheibah.videoyar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.util.Locale

val Accent = Color(0xFF0F766E)
val Ink = Color(0xFF17212B)
val Muted = Color(0xFF6B7785)
val Page = Color(0xFFF4F6F8)

private val colors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    background = Page,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    onSurfaceVariant = Muted,
)

@Composable
fun VideoYarTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}

/** Minimal line icons (24x24). */
object Icons {
    val Send = line("M21 3L3 10.5l7 2.5 2.5 7z M10 13l11-10")
    val Download = line("M12 4v11 M7 11l5 5 5-5 M5 20h14")
    val Close = line("M6 6l12 12 M18 6L6 18")
    val Link = line("M10 14l4-4 M9 17l-1.5 1.5a3.5 3.5 0 0 1-5-5L6 10a3.5 3.5 0 0 1 5 0 M15 7l1.5-1.5a3.5 3.5 0 0 1 5 5L18 14a3.5 3.5 0 0 1-5 0")
    val Open = line("M14 5h5v5 M19 5l-8 8 M17 14v5H5V7h5")
    val Refresh = line("M20 11a8 8 0 1 0-2 6 M20 4v7h-7")
    val User = line("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8z M4 20c1-4 4-6 8-6s7 2 8 6")

    private fun line(path: String): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}

/** A flat white surface with a soft shadow; clickable when [onClick] is given. */
@Composable
fun Soft(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    color: Color = Color.White,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var m = modifier
        .shadow(8.dp, shape, ambientColor = Color(0x55000000), spotColor = Color(0x55000000))
        .background(color, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m, contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides if (color == Accent) Color.White else Ink, content = content)
    }
}

/** Icon + label on a [Soft] pill. */
@Composable
fun SoftButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Soft(modifier, RoundedCornerShape(50), if (selected) Accent else Color.White, onClick) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(19.dp), tint = if (selected) Color.White else Accent)
            Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

fun persianDigits(text: String): String =
    text.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

fun sizeLabel(quality: Quality): String {
    if (quality.bytes <= 0) return "حجم نامشخص"
    val mb = quality.bytes / (1024.0 * 1024.0)
    val number = if (mb < 10) String.format(Locale.US, "%.1f", mb) else mb.toInt().toString()
    val prefix = if (quality.exact) "" else "~"
    return prefix + persianDigits(number.replace('.', '٫')) + " مگ"
}

fun friendlyError(error: Throwable): String {
    val text = error.message.orEmpty()
    return when {
        listOf("No video", "no video", "Unsupported URL").any { it in text } ->
            "در این لینک ویدیویی پیدا نشد."
        listOf("Sign in", "login", "log in", "authentication", "NSFW", "Private").any { it in text } ->
            "این ویدیو خصوصی یا محدود است و بدون ورود به حساب دانلود نمی‌شود."
        listOf("timed out", "Unable to download", "resolve", "Connection", "SSL", "403").any { it in text } ->
            "ارتباط با سایت برقرار نشد. فیلترشکن را بررسی کنید."
        else -> text.lines().lastOrNull { it.isNotBlank() }?.take(200) ?: "خطای ناشناخته"
    }
}
