package ir.sheibah.reelsyar

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

object Exporter {
    fun logoFile(context: Context) = File(context.filesDir, "logo.png")

    /** عرض و ارتفاع ویدیو پس از اعمال چرخش. */
    private fun size(context: Context, uri: Uri): Pair<Int, Int> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            check(w > 0 && h > 0) { "اندازه‌ی ویدیو خوانده نشد" }
            return if (n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) h to w else w to h
        } finally {
            r.release()
        }
    }

    /** باید روی ترد اصلی صدا زده شود. خروجی: آدرس فایل در گالری. */
    suspend fun export(context: Context, p: Project, s: Settings, progress: (Int) -> Unit): Uri {
        val uri = Uri.parse(p.source)
        val (w, h) = withContext(Dispatchers.IO) { size(context, uri) }
        val scale = min(1f, 1080f / min(w, h))
        val outW = (w * scale / 2).roundToInt() * 2
        val outH = (h * scale / 2).roundToInt() * 2

        val overlays = mutableListOf<TextureOverlay>()
        val subs = p.subs.filter { it.endMs > p.trimStartMs && it.startMs < p.trimEndMs && it.text.isNotBlank() }
        if (p.burnSubs && subs.isNotEmpty()) overlays.add(SubtitleOverlay(subs, p.trimStartMs, outW, s))
        if (p.useLogo && logoFile(context).exists()) logo(context, outW, outH, s)?.let { overlays.add(it) }

        val effects = mutableListOf<Effect>(
            Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_SCALE_TO_FIT),
        )
        if (overlays.isNotEmpty()) effects.add(OverlayEffect(ImmutableList.copyOf(overlays)))

        val item = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(p.trimStartMs)
                    .setEndPositionMs(p.trimEndMs)
                    .build(),
            )
            .build()
        val edited = EditedMediaItem.Builder(item).setEffects(Effects(emptyList(), effects)).build()
        val composition = Composition.Builder(ImmutableList.of(EditedMediaItemSequence(ImmutableList.of(edited))))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        val temp = File(context.cacheDir, "export-${p.id}.mp4")
        temp.delete()
        try {
            coroutineScope {
                var transformer: Transformer? = null
                val poll = launch {
                    val holder = ProgressHolder()
                    while (isActive) {
                        if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
                        delay(400)
                    }
                }
                suspendCancellableCoroutine<Unit> { cont ->
                    val encoder = DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(
                            VideoEncoderSettings.Builder().setBitrate(s["bitrate"].toInt() * 1_000_000).build(),
                        )
                        .build()
                    val t = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(encoder)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                cont.resume(Unit)
                            }

                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                cont.resumeWithException(exportException)
                            }
                        })
                        .build()
                    transformer = t
                    cont.invokeOnCancellation { t.cancel() }
                    t.start(composition, temp.absolutePath)
                }
                poll.cancel()
            }
            return withContext(Dispatchers.IO) { saveToGallery(context, temp) }
        } finally {
            temp.delete()
        }
    }

    private fun saveToGallery(context: Context, file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "reel-${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ReelsYar/Ready")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("ذخیره در گالری ناموفق بود")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun logo(context: Context, outW: Int, outH: Int, s: Settings): BitmapOverlay? {
        val src = BitmapFactory.decodeFile(logoFile(context).path) ?: return null
        val w = (outW * s.float("logoSize")).roundToInt().coerceAtLeast(2)
        val h = (w.toFloat() * src.height / src.width).roundToInt().coerceAtLeast(2)
        val bitmap = Bitmap.createScaledBitmap(src, w, h, true)
        val margin = outW * 0.04f
        val x = 1f - 2f * (margin + w / 2f) / outW
        val y = 1f - 2f * (margin + h / 2f) / outH
        val corner = s["logoCorner"]
        val settings = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(if (corner[1] == 'r') x else -x, if (corner[0] == 't') y else -y)
            .setOverlayFrameAnchor(0f, 0f)
            .setAlphaScale(s.float("logoAlpha"))
            .build()
        return object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap
            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings
        }
    }

    private class SubtitleOverlay(
        private val subs: List<Sub>,
        private val trimStartMs: Long,
        private val width: Int,
        s: Settings,
    ) : BitmapOverlay() {
        private val box = s["subBox"] == "1"
        private val textSize = width * s.float("subSize")
        private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private val cache = HashMap<String, Bitmap>()
        private var firstUs: Long? = null
        private val settings = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(0f, s.float("subY"))
            .setOverlayFrameAnchor(0f, 0f)
            .build()

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            // اولین فریم خروجی همان نقطه‌ی شروع برش است.
            val first = firstUs ?: presentationTimeUs.also { firstUs = it }
            val at = trimStartMs + (presentationTimeUs - first) / 1000
            val sub = subs.firstOrNull { at >= it.startMs && at < it.endMs } ?: return empty
            return cache.getOrPut(sub.id) { render(sub.text) }
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

        private fun render(text: String): Bitmap {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = this@SubtitleOverlay.textSize
                typeface = Typeface.DEFAULT_BOLD
                if (!box) setShadowLayer(textSize * 0.15f, 0f, textSize * 0.05f, Color.BLACK)
            }
            val max = (width * 0.86f).toInt()
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, max)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.RTL)
                .setLineSpacing(0f, 1.15f)
                .build()
            val pad = textSize * 0.4f
            val bitmap = Bitmap.createBitmap(width, (layout.height + pad * 2).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val left = (width - max) / 2f
            if (box) {
                val line = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
                canvas.drawRoundRect(
                    width / 2f - line / 2f - pad, 0f, width / 2f + line / 2f + pad, bitmap.height.toFloat(),
                    pad, pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xA6000000.toInt() },
                )
            }
            canvas.translate(left, pad)
            layout.draw(canvas)
            return bitmap
        }
    }
}
