package ir.sheibah.videoyar

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

@Composable
fun VideoYarTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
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
