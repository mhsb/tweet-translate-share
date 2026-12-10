package ir.sheibah.tweettranslateshare.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import ir.sheibah.tweettranslateshare.card.CardLayout.PADDING
import ir.sheibah.tweettranslateshare.data.TweetData
import ir.sheibah.tweettranslateshare.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/**
 * Renders a tweet as a PNG (original text only, no translation).
 * Layout is described as a list of blocks stacked top to bottom; add or reorder blocks in [Painter.build].
 */
class CardRenderer(private val context: Context) {

    data class Result(val cardFile: File, val photoFiles: List<File>)

    /** Downloads images, builds the card and writes it to [outDir]. */
    suspend fun render(tweet: TweetData, dark: Boolean, outDir: File): Result {
        outDir.mkdirs()
        val mediaUrls = tweet.photoUrls + listOfNotNull(tweet.videoThumbUrl)

        val (avatarBytes, mediaBytes) = coroutineScope {
            val avatar = async { tweet.avatarUrl?.let { Http.downloadBytes(it) } }
            val media = mediaUrls.map { url -> async { Http.downloadBytes(url) } }
            avatar.await() to media.map { it.await() }
        }

        // Keep the original photo files too, so they can be sent separately if the setting is on.
        val photoFiles = tweet.photoUrls.indices.mapNotNull { i ->
            mediaBytes.getOrNull(i)?.let { bytes -> File(outDir, "photo_$i.jpg").also { it.writeBytes(bytes) } }
        }

        val cardFile = withContext(Dispatchers.Default) {
            val palette = if (dark) CardLayout.DARK else CardLayout.LIGHT
            val typeface = loadTypeface()
            val media = mediaBytes.mapIndexedNotNull { i, bytes ->
                bytes?.let { decodeSampled(it, 720) }?.let { bmp ->
                    Media(bmp, isVideo = i >= tweet.photoUrls.size && tweet.videoThumbUrl != null)
                }
            }
            val avatar = avatarBytes?.let { decodeSampled(it, 240) }

            val bitmap = Painter(palette, typeface).draw(tweet, avatar, media)
            File(outDir, "card.png").also { file ->
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
        return Result(cardFile, photoFiles)
    }

    private fun loadTypeface(): Typeface? =
        runCatching { Typeface.createFromAsset(context.assets, CardLayout.CUSTOM_FONT_ASSET) }.getOrNull()

    private fun decodeSampled(bytes: ByteArray, reqWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    private class Media(val bitmap: Bitmap, val isVideo: Boolean)

    private class Block(val height: Float, val draw: (Canvas, Float) -> Unit)

    private class Painter(private val palette: CardLayout.Palette, private val typeface: Typeface?) {

        private val contentWidth = CardLayout.WIDTH - 2 * PADDING
        private val blocks = mutableListOf<Block>()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = CardLayout.QUOTE_STROKE
            color = palette.border
        }
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(160, 0, 0, 0) }
        private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

        fun draw(tweet: TweetData, avatar: Bitmap?, media: List<Media>): Bitmap {
            build(tweet, avatar, media)

            val contentHeight = blocks.sumOf { it.height.toDouble() }.toFloat()
            val totalHeight = contentHeight + 2 * PADDING
            // Scale down very long tweets so the bitmap stays within sane memory limits.
            val scale = min(1f, CardLayout.MAX_HEIGHT / totalHeight)
            val bitmap = Bitmap.createBitmap(
                (CardLayout.WIDTH * scale).toInt(),
                (totalHeight * scale).toInt(),
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            canvas.drawColor(palette.background)

            var y = PADDING
            for (block in blocks) {
                block.draw(canvas, y)
                y += block.height
            }
            return bitmap
        }

        private fun build(tweet: TweetData, avatar: Bitmap?, media: List<Media>) {
            addHeader(tweet, avatar)
            addSpacer(CardLayout.SECTION_GAP)

            tweet.text.split("\n").forEach { line ->
                if (line.isBlank()) {
                    addSpacer(CardLayout.EMPTY_LINE_HEIGHT)
                } else {
                    addText(textLayout(line, CardLayout.BODY_SIZE, palette.text), PADDING)
                    addSpacer(CardLayout.LINE_GAP)
                }
            }
            if (tweet.text.isBlank() && media.isEmpty()) {
                addSpacer(CardLayout.EMPTY_LINE_HEIGHT)
            }

            if (media.isNotEmpty()) {
                addSpacer(CardLayout.SECTION_GAP)
                addPhotoGrid(media.take(4))
            }

            tweet.quote?.let { addQuote(it) }
        }

        private fun addHeader(tweet: TweetData, avatar: Bitmap?) {
            val textX = PADDING + CardLayout.AVATAR_SIZE + CardLayout.HEADER_TEXT_GAP
            val textWidth = (contentWidth - CardLayout.AVATAR_SIZE - CardLayout.HEADER_TEXT_GAP).toInt()

            val name = textLayout(
                tweet.authorName.ifBlank { tweet.handle }, CardLayout.NAME_SIZE, palette.text,
                bold = true, width = textWidth, maxLines = 1,
            )
            val handle = textLayout(
                "@${tweet.handle}", CardLayout.HANDLE_SIZE, palette.muted, width = textWidth, maxLines = 1,
            )
            val date = textLayout(
                tweet.createdAt, CardLayout.DATE_SIZE, palette.muted, width = textWidth, maxLines = 1,
            )
            val textHeight = name.height + 6f + handle.height + 6f + date.height
            val height = maxOf(CardLayout.AVATAR_SIZE, textHeight.toFloat())

            blocks += Block(height) { canvas, top ->
                drawAvatar(canvas, avatar, PADDING, top, CardLayout.AVATAR_SIZE)
                canvas.save()
                canvas.translate(textX, top)
                name.draw(canvas)
                canvas.translate(0f, name.height + 6f)
                handle.draw(canvas)
                canvas.translate(0f, handle.height + 6f)
                date.draw(canvas)
                canvas.restore()
            }
        }

        private fun drawAvatar(canvas: Canvas, avatar: Bitmap?, x: Float, y: Float, size: Float) {
            val rect = RectF(x, y, x + size, y + size)
            if (avatar == null) {
                fillPaint.color = palette.placeholder
                canvas.drawOval(rect, fillPaint)
            } else {
                drawCropped(canvas, avatar, rect, size / 2)
            }
        }

        private fun addPhotoGrid(media: List<Media>) {
            val gap = CardLayout.PHOTO_GAP
            val half = (contentWidth - gap) / 2
            when (media.size) {
                1 -> addPhotoRow(listOf(media[0] to CardLayout.SINGLE_PHOTO_HEIGHT), gap)
                2 -> addPhotoRow(listOf(media[0] to half, media[1] to half), gap)
                3 -> {
                    blocks += Block(CardLayout.WIDE_TOP_PHOTO_HEIGHT + gap + CardLayout.SMALL_PHOTO_HEIGHT) { c, top ->
                        drawMedia(c, media[0], RectF(PADDING, top, PADDING + contentWidth, top + CardLayout.WIDE_TOP_PHOTO_HEIGHT))
                        val bottomTop = top + CardLayout.WIDE_TOP_PHOTO_HEIGHT + gap
                        drawMedia(c, media[1], RectF(PADDING, bottomTop, PADDING + half, bottomTop + CardLayout.SMALL_PHOTO_HEIGHT))
                        drawMedia(c, media[2], RectF(PADDING + half + gap, bottomTop, PADDING + contentWidth, bottomTop + CardLayout.SMALL_PHOTO_HEIGHT))
                    }
                    addSpacer(CardLayout.SECTION_GAP / 2)
                }
                4 -> {
                    blocks += Block(half * 2 + gap) { c, top ->
                        val second = top + half + gap
                        drawMedia(c, media[0], RectF(PADDING, top, PADDING + half, top + half))
                        drawMedia(c, media[1], RectF(PADDING + half + gap, top, PADDING + contentWidth, top + half))
                        drawMedia(c, media[2], RectF(PADDING, second, PADDING + half, second + half))
                        drawMedia(c, media[3], RectF(PADDING + half + gap, second, PADDING + contentWidth, second + half))
                    }
                    addSpacer(CardLayout.SECTION_GAP / 2)
                }
                else -> Unit
            }
        }

        /** Places a row of photos side by side. Each pair is (media, width) or (media, height) for single photos. */
        private fun addPhotoRow(items: List<Pair<Media, Float>>, gap: Float) {
            val height = if (items.size == 1) items[0].second else items[0].second
            blocks += Block(height) { c, top ->
                if (items.size == 1) {
                    drawMedia(c, items[0].first, RectF(PADDING, top, PADDING + contentWidth, top + height))
                } else {
                    var x = PADDING
                    for ((m, w) in items) {
                        drawMedia(c, m, RectF(x, top, x + w, top + w))
                        x += w + gap
                    }
                }
            }
            addSpacer(CardLayout.SECTION_GAP / 2)
        }

        private fun drawMedia(canvas: Canvas, media: Media, rect: RectF) {
            drawCropped(canvas, media.bitmap, rect, CardLayout.PHOTO_RADIUS)
            if (media.isVideo) {
                val cx = rect.centerX()
                val cy = rect.centerY()
                val r = CardLayout.VIDEO_BADGE_RADIUS
                canvas.drawCircle(cx, cy, r, badgePaint)
                val triangle = Path().apply {
                    moveTo(cx - r * 0.35f, cy - r * 0.5f)
                    lineTo(cx + r * 0.55f, cy)
                    lineTo(cx - r * 0.35f, cy + r * 0.5f)
                    close()
                }
                canvas.drawPath(triangle, playPaint)
            }
        }

        private fun addQuote(quote: TweetData) {
            val innerWidth = contentWidth - 2 * CardLayout.QUOTE_PADDING
            val header = textLayout(
                "${quote.authorName.ifBlank { quote.handle }}  @${quote.handle}",
                CardLayout.QUOTE_NAME_SIZE, palette.muted, bold = true,
                width = innerWidth.toInt(), maxLines = 1,
            )
            val bodyLayouts = quote.text.split("\n").filter { it.isNotBlank() }
                .map { textLayout(it, CardLayout.QUOTE_BODY_SIZE, palette.text, width = innerWidth.toInt()) }

            val bodyHeight = bodyLayouts.sumOf { it.height.toDouble() }.toFloat() +
                CardLayout.LINE_GAP * bodyLayouts.size
            val height = 2 * CardLayout.QUOTE_PADDING + header.height + 12f + bodyHeight

            addSpacer(CardLayout.SECTION_GAP)
            blocks += Block(height) { c, top ->
                val rect = RectF(PADDING, top, PADDING + contentWidth, top + height)
                fillPaint.color = palette.quoteBackground
                c.drawRoundRect(rect, CardLayout.QUOTE_RADIUS, CardLayout.QUOTE_RADIUS, fillPaint)
                c.drawRoundRect(rect, CardLayout.QUOTE_RADIUS, CardLayout.QUOTE_RADIUS, strokePaint)

                c.save()
                c.translate(PADDING + CardLayout.QUOTE_PADDING, top + CardLayout.QUOTE_PADDING)
                header.draw(c)
                c.translate(0f, header.height + 12f)
                for (layout in bodyLayouts) {
                    layout.draw(c)
                    c.translate(0f, layout.height + CardLayout.LINE_GAP)
                }
                c.restore()
            }
            addSpacer(CardLayout.SECTION_GAP / 2)
        }

        private fun addText(layout: StaticLayout, x: Float) {
            blocks += Block(layout.height.toFloat()) { c, top ->
                c.save()
                c.translate(x, top)
                layout.draw(c)
                c.restore()
            }
        }

        private fun addSpacer(height: Float) {
            blocks += Block(height) { _, _ -> }
        }

        /**
         * Text layout for one line/paragraph. Direction is decided per paragraph (first strong
         * character), so Persian lines align right and English lines align left.
         */
        private fun textLayout(
            text: String,
            size: Float,
            color: Int,
            bold: Boolean = false,
            width: Int = contentWidth.toInt(),
            maxLines: Int = Int.MAX_VALUE,
        ): StaticLayout {
            val face = typeface ?: Typeface.DEFAULT
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face
            }
            val safeText = text.ifEmpty { " " }
            val builder = StaticLayout.Builder.obtain(safeText, 0, safeText.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(0f, CardLayout.LINE_SPACING_MULT)
                .setIncludePad(false)
            if (maxLines != Int.MAX_VALUE) {
                builder.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setEllipsizedWidth(width)
            }
            return builder.build()
        }

        private fun drawCropped(canvas: Canvas, bitmap: Bitmap, rect: RectF, radius: Float) {
            val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(path)
            val scale = maxOf(rect.width() / bitmap.width, rect.height() / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val dst = RectF(rect.centerX() - w / 2, rect.centerY() - h / 2, rect.centerX() + w / 2, rect.centerY() + h / 2)
            canvas.drawBitmap(bitmap, null, dst, fillPaint)
            canvas.restore()
        }
    }
}
