package ir.sheibah.slimvideo

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File

/**
 * فشرده‌سازی یک ویدیو با Media3 Transformer (انکودر سخت‌افزاری).
 * همه‌ی متدها باید روی نخ اصلی صدا زده شوند.
 */
class CompressEngine(private val ctx: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val holder = ProgressHolder()
    private var transformer: Transformer? = null
    private var onProgress: ((Float) -> Unit)? = null

    private val poll = object : Runnable {
        override fun run() {
            val t = transformer ?: return
            if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                onProgress?.invoke((holder.progress / 100f).coerceIn(0f, 1f))
            }
            handler.postDelayed(this, 700)
        }
    }

    fun start(
        plan: Plan,
        out: File,
        onProgress: (Float) -> Unit,
        onFinish: (Throwable?) -> Unit,
    ) {
        this.onProgress = onProgress

        val settings = VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrate)
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(settings)
            .setEnableFallback(true)
            .build()

        val t = Transformer.Builder(ctx)
            .setVideoMimeType(if (plan.hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopPolling()
                    onFinish(null)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    stopPolling()
                    onFinish(exportException)
                }
            })
            .build()
        transformer = t

        val effects = if (plan.scale) {
            Effects(
                emptyList(),
                listOf<Effect>(
                    Presentation.createForWidthAndHeight(
                        plan.outWidth, plan.outHeight, Presentation.LAYOUT_SCALE_TO_FIT
                    )
                )
            )
        } else {
            Effects.EMPTY
        }
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(plan.item.uri))
            .setEffects(effects)
            .build()

        t.start(edited, out.absolutePath)
        handler.postDelayed(poll, 700)
    }

    fun cancel() {
        stopPolling()
        transformer?.cancel()
        transformer = null
    }

    private fun stopPolling() {
        handler.removeCallbacks(poll)
    }
}
