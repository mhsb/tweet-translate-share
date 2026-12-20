package ir.sheibah.slimvideo

import android.media.MediaCodecList
import kotlin.math.roundToInt

object Encoders {
    /** آیا گوشی انکودر سخت‌افزاری HEVC دارد؟ */
    val hasHevc: Boolean by lazy {
        try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder &&
                    info.isHardwareAccelerated &&
                    info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        } catch (e: Exception) {
            false
        }
    }
}

object Planner {
    const val MIN_SIZE = 20L * 1024 * 1024
    private const val AUDIO_BPS = 128_000L
    private const val HEVC_FACTOR = 0.62

    fun plan(item: VideoItem, profile: Profile, useHevc: Boolean): Plan {
        var w = item.width
        var h = item.height
        var scale = false
        val short = minOf(w, h)
        if (short > profile.maxShortSide) {
            val f = profile.maxShortSide.toFloat() / short
            w = even((w * f).roundToInt())
            h = even((h * f).roundToInt())
            scale = true
        }

        val hevc = useHevc && Encoders.hasHevc
        val srcEfficient = item.codec.contains("hevc", true) ||
            item.codec.contains("av01", true) ||
            item.codec.contains("vp9", true)

        val fps = item.fps.coerceIn(15f, 60f)
        val factor = if (hevc) HEVC_FACTOR else 1.0
        val byBpp = w.toDouble() * h * fps * profile.bpp * factor

        // بیت‌ریت تصویر اصلی، و معادلش در کدک مقصد (HEVC حدود ۶۲٪ بیت لازم دارد)
        val origVideo = (item.bitrate - AUDIO_BPS).coerceAtLeast(400_000L).toDouble()
        val equivalent = if (srcEfficient && !hevc) origVideo / HEVC_FACTOR else origVideo

        val vBps = minOf(byBpp.coerceAtLeast(1_200_000.0), equivalent * 0.70)
            .coerceAtLeast(600_000.0)
            .toLong()

        val est = (vBps + AUDIO_BPS) * item.durationMs / 8_000L
        return Plan(item, w, h, scale, vBps.toInt(), hevc, est)
    }

    private fun even(v: Int): Int = maxOf(2, v / 2 * 2)
}
