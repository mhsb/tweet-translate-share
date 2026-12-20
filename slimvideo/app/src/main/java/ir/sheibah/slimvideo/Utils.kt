package ir.sheibah.slimvideo

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.sync.Semaphore
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

fun faDigits(s: String): String {
    val sb = StringBuilder(s.length)
    for (ch in s) {
        sb.append(
            when (ch) {
                in '0'..'9' -> '۰' + (ch - '0')
                '.' -> '٫'
                else -> ch
            }
        )
    }
    return sb.toString()
}

fun faInt(n: Int): String = faDigits(n.toString())

fun faSize(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    return if (gb >= 1.0) {
        faDigits(String.format(Locale.US, "%.1f", gb)) + " گیگابایت"
    } else {
        faDigits((bytes / 1_048_576.0).roundToInt().toString()) + " مگابایت"
    }
}

fun faDuration(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    val raw = if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    } else {
        String.format(Locale.US, "%d:%02d", m, sec)
    }
    return faDigits(raw)
}

fun faEta(seconds: Long): String {
    val min = (seconds / 60).toInt()
    return when {
        seconds < 90 -> "کمتر از دو دقیقه"
        min < 60 -> "حدود ${faInt(min)} دقیقه"
        else -> "حدود ${faInt(min / 60)} ساعت و ${faInt(min % 60)} دقیقه"
    }
}

fun resolutionLabel(shortSide: Int): String = when {
    shortSide >= 2160 -> "4K"
    shortSide >= 1440 -> "2K"
    shortSide >= 1080 -> "Full HD"
    shortSide >= 720 -> "HD"
    else -> "SD"
}

object Jalali {
    private val months = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    fun format(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val (jy, jm, jd) = gregorianToJalali(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )
        val time = String.format(
            Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)
        )
        return "${faInt(jd)} ${months[jm - 1]} ${faInt(jy)} · ${faDigits(time)}"
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
            ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + (days / 31)
            jd = 1 + (days % 31)
        } else {
            jm = 7 + ((days - 186) / 30)
            jd = 1 + ((days - 186) % 30)
        }
        return Triple(jy, jm, jd)
    }
}

/** کش کوچک بندانگشتی؛ برای گوشی‌های کم‌رم عمداً کوچک و با همزمانی محدود. */
object ThumbCache {
    private val cache = LruCache<String, ImageBitmap>(60)
    val gate = Semaphore(2)
    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, value: ImageBitmap) {
        cache.put(key, value)
    }
}
