package ir.sheibah.slimvideo

import android.net.Uri

/** یک ویدیوی پوشه‌ی دوربین؛ width/height بعد از اعمال چرخش (همان چیزی که کاربر می‌بیند). */
data class VideoItem(
    val id: Long,
    val uri: Uri,
    val volume: String,
    val name: String,
    val size: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Float,
    val codec: String,
    val dateTaken: Long,
    val relativePath: String,
) {
    /** بیت‌ریت کل فایل (صدا + تصویر) بر حسب bps */
    val bitrate: Long get() = if (durationMs > 0) size * 8_000L / durationMs else 0L
    val shortSide: Int get() = minOf(width, height)
}

enum class Profile(
    val title: String,
    val hint: String,
    /** bits per pixel per frame برای H.264 */
    val bpp: Float,
    val maxShortSide: Int,
) {
    QUALITY("کیفیت بالا", "رزولوشن حفظ می‌شود و افت کیفیت تقریباً دیده نمی‌شود.", 0.11f, Int.MAX_VALUE),
    BALANCED("متعادل", "حداکثر Full HD؛ فایل‌های کوچک‌تر با کیفیت خوب.", 0.075f, 1080),
    SAVER("کم‌حجم", "حداکثر HD؛ بیشترین صرفه‌جویی در فضا.", 0.05f, 720),
}

data class Plan(
    val item: VideoItem,
    val outWidth: Int,
    val outHeight: Int,
    val scale: Boolean,
    val videoBitrate: Int,
    val hevc: Boolean,
    val estOutBytes: Long,
) {
    val savedBytes: Long get() = (item.size - estOutBytes).coerceAtLeast(0)
    val savedPercent: Int get() = if (item.size > 0) (savedBytes * 100 / item.size).toInt() else 0
    val isCandidate: Boolean
        get() = item.size >= Planner.MIN_SIZE && estOutBytes <= item.size * 0.70
}

/** یک فایل فشرده‌شده که منتظر جایگزینی با اصلش است. */
data class Swap(
    val origUri: String,
    val newUri: String,
    val origName: String,
    val origSize: Long,
    val newSize: Long,
    val dateTaken: Long,
)

sealed interface RunState {
    data object Idle : RunState
    data class Running(
        val index: Int,
        val total: Int,
        val name: String,
        val fileProgress: Float,
        val savedSoFar: Long,
        val startedAt: Long,
        val note: String?,
    ) : RunState
}

data class Summary(
    val done: Int,
    val failed: Int,
    val noGain: Int,
    val message: String?,
    val remaining: List<Plan>,
)

enum class SortKey { SIZE, DATE }

object AppInfo {
    const val NAME = "ایناروبگیربچلون"
    const val SITE = "inarobeg.ir/becheloon"
}
