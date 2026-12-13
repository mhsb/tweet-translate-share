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
import android.text.Layout
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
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
import java.text.SimpleDateFormat
import java.util.Locale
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
        val quote = tweet.quote
        val parent = tweet.parent
        val quoteMediaUrl = quote?.photoUrls?.firstOrNull() ?: quote?.videoThumbUrl

        val downloaded = coroutineScope {
            val avatar = async { tweet.avatarUrl?.let { Http.downloadBytes(it) } }
            val media = mediaUrls.map { url -> async { Http.downloadBytes(url) } }
            val quoteAvatar = async { quote?.avatarUrl?.let { Http.downloadBytes(it) } }
            val quoteMedia = async { quoteMediaUrl?.let { Http.downloadBytes(it) } }
            val parentAvatar = async { parent?.avatarUrl?.let { Http.downloadBytes(it) } }
            Downloaded(
                avatar.await(), media.map { it.await() },
                quoteAvatar.await(), quoteMedia.await(), parentAvatar.await(),
            )
        }
        val mediaBytes = downloaded.media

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
            val images = Images(
                avatar = downloaded.avatar?.let { decodeSampled(it, 240) },
                quoteAvatar = downloaded.quoteAvatar?.let { decodeSampled(it, 160) },
                quoteMedia = downloaded.quoteMedia?.let { decodeSampled(it, 720) }?.let {
                    Media(it, isVideo = quote?.photoUrls.isNullOrEmpty() && quote?.videoThumbUrl != null)
                },
                parentAvatar = downloaded.parentAvatar?.let { decodeSampled(it, 200) },
                media = media,
            )

            val bitmap = Painter(palette, typeface).draw(tweet, images)
            File(outDir, "card.png").also { file ->
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
        return Result(cardFile, photoFiles)
    }

    private class Downloaded(
        val avatar: ByteArray?,
        val media: List<ByteArray?>,
        val quoteAvatar: ByteArray?,
        val quoteMedia: ByteArray?,
        val parentAvatar: ByteArray?,
    )

    private class Images(
        val avatar: Bitmap?,
        val quoteAvatar: Bitmap?,
        val quoteMedia: Media?,
        val parentAvatar: Bitmap?,
        val media: List<Media>,
    )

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

        fun draw(tweet: TweetData, images: Images): Bitmap {
            build(tweet, images)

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

        /** Same look as the tweet detail view in the X app: thread parent, header, text, media, quote, time, metrics. */
        private fun build(tweet: TweetData, images: Images) {
            tweet.parent?.let { addParent(it, images.parentAvatar) }
            addHeader(tweet, images.avatar)
            addSpacer(CardLayout.SECTION_GAP)

            if (tweet.parent == null && !tweet.replyToHandle.isNullOrBlank()) {
                addText(replyingToLayout(tweet.replyToHandle), PADDING)
                addSpacer(CardLayout.LINE_GAP + 8f)
            }

            tweet.text.split("\n").forEach { line ->
                if (line.isBlank()) {
                    addSpacer(CardLayout.EMPTY_LINE_HEIGHT)
                } else {
                    addText(textLayout(line, CardLayout.BODY_SIZE, palette.text), PADDING)
                    addSpacer(CardLayout.LINE_GAP)
                }
            }
            if (tweet.text.isBlank() && images.media.isEmpty()) {
                addSpacer(CardLayout.EMPTY_LINE_HEIGHT)
            }

            if (images.media.isNotEmpty()) {
                addSpacer(CardLayout.SECTION_GAP)
                addPhotoGrid(images.media.take(4))
            }

            tweet.quote?.let { addQuote(it, images.quoteAvatar, images.quoteMedia) }

            addSpacer(CardLayout.SECTION_GAP / 2)
            addMetaLine(tweet)
            addMetrics(tweet)
        }

        // ---- thread parent ----

        private fun addParent(parent: TweetData, avatar: Bitmap?) {
            val size = CardLayout.PARENT_AVATAR_SIZE
            val textX = PADDING + size + 24f
            val textWidth = (contentWidth - size - 24f).toInt()

            val nameWidth = textWidth - if (parent.verified) 2 * CardLayout.BADGE_RADIUS + 12f else 0f
            val name = textLayout(
                parent.authorName.ifBlank { parent.handle }, CardLayout.PARENT_NAME_SIZE, palette.text,
                bold = true, width = nameWidth.toInt(), maxLines = 1,
            )
            val handle = textLayout(
                "@${parent.handle}", CardLayout.PARENT_HANDLE_SIZE, palette.muted, width = textWidth, maxLines = 1,
            )
            val body = parent.text.split("\n").filter { it.isNotBlank() }
                .map { textLayout(it, CardLayout.PARENT_BODY_SIZE, palette.text, width = textWidth) }
            val bodyHeight = body.sumOf { it.height.toDouble() }.toFloat() + CardLayout.LINE_GAP * body.size
            val textHeight = name.height + 2f + handle.height + 14f + bodyHeight
            val height = maxOf(size + 24f, textHeight) + 28f

            blocks += Block(height) { c, top ->
                drawAvatar(c, avatar, PADDING, top, size)
                // Connector from this avatar down to the avatar of the reply.
                fillPaint.color = palette.border
                val lineX = PADDING + size / 2
                c.drawRect(
                    lineX - CardLayout.CONNECTOR_WIDTH / 2, top + size + 10f,
                    lineX + CardLayout.CONNECTOR_WIDTH / 2, top + height, fillPaint,
                )
                c.save()
                c.translate(textX, top)
                name.draw(c)
                if (parent.verified) {
                    drawBadge(c, textX + name.getLineWidth(0) + 12f + CardLayout.BADGE_RADIUS - textX, name.height / 2f)
                }
                c.translate(0f, name.height + 2f)
                handle.draw(c)
                c.translate(0f, handle.height + 14f)
                for (l in body) {
                    l.draw(c)
                    c.translate(0f, l.height + CardLayout.LINE_GAP)
                }
                c.restore()
            }
        }

        // ---- main header ----

        private fun addHeader(tweet: TweetData, avatar: Bitmap?) {
            val textX = PADDING + CardLayout.AVATAR_SIZE + CardLayout.HEADER_TEXT_GAP
            val textWidth = (contentWidth - CardLayout.AVATAR_SIZE - CardLayout.HEADER_TEXT_GAP).toInt()
            val badgeSpace = if (tweet.verified) 2 * CardLayout.BADGE_RADIUS + 14f else 0f

            val name = textLayout(
                tweet.authorName.ifBlank { tweet.handle }, CardLayout.NAME_SIZE, palette.text,
                bold = true, width = (textWidth - badgeSpace).toInt(), maxLines = 1,
            )
            val handle = textLayout(
                "@${tweet.handle}", CardLayout.HANDLE_SIZE, palette.muted, width = textWidth, maxLines = 1,
            )
            val textHeight = name.height + 6f + handle.height
            val height = maxOf(CardLayout.AVATAR_SIZE, textHeight.toFloat())
            val textTop = (height - textHeight) / 2f

            blocks += Block(height) { canvas, top ->
                drawAvatar(canvas, avatar, PADDING, top, CardLayout.AVATAR_SIZE)
                canvas.save()
                canvas.translate(textX, top + textTop)
                name.draw(canvas)
                if (tweet.verified) {
                    drawBadge(canvas, name.getLineWidth(0) + 14f + CardLayout.BADGE_RADIUS, name.height / 2f)
                }
                canvas.translate(0f, name.height + 6f)
                handle.draw(canvas)
                canvas.restore()
            }
        }

        /** Blue verified badge centred at ([cx], [cy]) in the current canvas translation. */
        private fun drawBadge(canvas: Canvas, cx: Float, cy: Float) {
            val r = CardLayout.BADGE_RADIUS
            fillPaint.color = palette.accent
            canvas.drawCircle(cx, cy, r, fillPaint)
            val check = Path().apply {
                moveTo(cx - r * 0.45f, cy + r * 0.02f)
                lineTo(cx - r * 0.1f, cy + r * 0.38f)
                lineTo(cx + r * 0.5f, cy - r * 0.32f)
            }
            canvas.drawPath(check, iconPaint(Color.WHITE, 3.5f))
        }

        private fun replyingToLayout(handle: String): StaticLayout {
            val prefix = "Replying to "
            val text = SpannableString("$prefix@$handle")
            text.setSpan(ForegroundColorSpan(palette.accent), prefix.length, text.length, 0)
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = CardLayout.META_SIZE
                color = palette.muted
                typeface = this@Painter.typeface ?: Typeface.DEFAULT
            }
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.LTR)
                .setIncludePad(false)
                .build()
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

        private fun addQuote(quote: TweetData, avatar: Bitmap?, media: Media?) {
            val pad = CardLayout.QUOTE_PADDING
            val innerWidth = contentWidth - 2 * pad
            val av = CardLayout.QUOTE_AVATAR_SIZE
            val headX = av + 16f
            val headWidth = innerWidth - headX
            val badgeSpace = if (quote.verified) 2 * CardLayout.BADGE_RADIUS * 0.8f + 12f else 0f

            val name = textLayout(
                quote.authorName.ifBlank { quote.handle }, CardLayout.QUOTE_NAME_SIZE, palette.text,
                bold = true, width = (headWidth * 0.55f - badgeSpace).toInt(), maxLines = 1,
            )
            val nameBlock = name.getLineWidth(0) + badgeSpace + 14f
            val handle = textLayout(
                "@${quote.handle}", CardLayout.QUOTE_NAME_SIZE - 4f, palette.muted,
                width = (headWidth - nameBlock).coerceAtLeast(120f).toInt(), maxLines = 1,
            )
            val headerHeight = maxOf(av, name.height.toFloat())

            val bodyLayouts = quote.text.split("\n").filter { it.isNotBlank() }
                .map { textLayout(it, CardLayout.QUOTE_BODY_SIZE, palette.text, width = innerWidth.toInt()) }
            val bodyHeight = bodyLayouts.sumOf { it.height.toDouble() }.toFloat() +
                CardLayout.LINE_GAP * bodyLayouts.size
            val mediaHeight = if (media != null) innerWidth * 0.56f else 0f
            val height = 2 * pad + headerHeight + 14f + bodyHeight +
                (if (media != null) 14f + mediaHeight else 0f)

            addSpacer(CardLayout.SECTION_GAP)
            blocks += Block(height) { c, top ->
                val rect = RectF(PADDING, top, PADDING + contentWidth, top + height)
                fillPaint.color = palette.quoteBackground
                c.drawRoundRect(rect, CardLayout.QUOTE_RADIUS, CardLayout.QUOTE_RADIUS, fillPaint)
                c.drawRoundRect(rect, CardLayout.QUOTE_RADIUS, CardLayout.QUOTE_RADIUS, strokePaint)

                val left = PADDING + pad
                var y = top + pad
                drawAvatar(c, avatar, left, y + (headerHeight - av) / 2f, av)
                c.save()
                c.translate(left + headX, y + (headerHeight - name.height) / 2f)
                name.draw(c)
                if (quote.verified) {
                    drawBadge(c, name.getLineWidth(0) + 12f + CardLayout.BADGE_RADIUS * 0.8f, name.height / 2f)
                }
                c.translate(nameBlock, 0f)
                handle.draw(c)
                c.restore()

                y += headerHeight + 14f
                c.save()
                c.translate(left, y)
                for (layout in bodyLayouts) {
                    layout.draw(c)
                    c.translate(0f, layout.height + CardLayout.LINE_GAP)
                }
                c.restore()
                y += bodyHeight

                if (media != null) {
                    y += 14f
                    drawMedia(c, media, RectF(left, y, left + innerWidth, y + mediaHeight))
                }
            }
            addSpacer(CardLayout.SECTION_GAP / 2)
        }

        // ---- time / views line and metrics row ----

        private fun formatTime(raw: String): String = try {
            val date = SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH).parse(raw)
            if (date == null) raw else SimpleDateFormat("H:mm • d MMM yy", Locale.ENGLISH).format(date)
        } catch (_: Exception) {
            raw
        }

        private fun compact(n: Long): String {
            fun one(d: Double): String {
                val s = if (d >= 100) String.format(Locale.ENGLISH, "%.0f", d) else String.format(Locale.ENGLISH, "%.1f", d)
                return s.removeSuffix(".0")
            }
            return when {
                n >= 1_000_000 -> one(n / 1_000_000.0) + "M"
                n >= 1_000 -> one(n / 1_000.0) + "K"
                else -> n.toString()
            }
        }

        private fun addMetaLine(tweet: TweetData) {
            val parts = listOfNotNull(
                formatTime(tweet.createdAt).takeIf { it.isNotBlank() },
                tweet.views?.let { "${compact(it)} Views" },
            )
            if (parts.isEmpty()) return
            val layout = textLayout(parts.joinToString(" • "), CardLayout.META_SIZE, palette.muted, maxLines = 1)
            addText(layout, PADDING)
            addSpacer(CardLayout.SECTION_GAP / 2)
        }

        private fun addMetrics(tweet: TweetData) {
            val metrics = listOfNotNull(
                tweet.replies?.let { Metric(0, it) },
                tweet.reposts?.let { Metric(1, it) },
                tweet.likes?.let { Metric(2, it) },
                tweet.views?.let { Metric(3, it) },
                tweet.bookmarks?.let { Metric(4, it) },
            )
            if (metrics.isEmpty()) return
            val layouts = metrics.map { textLayout(compact(it.value), CardLayout.METRIC_SIZE, palette.muted, width = 200, maxLines = 1) }
            val icon = CardLayout.METRIC_ICON
            val height = maxOf(icon, layouts.maxOf { it.height }.toFloat()) + 36f
            val column = contentWidth / metrics.size

            blocks += Block(height) { c, top ->
                // Hairline above the row.
                fillPaint.color = palette.border
                c.drawRect(PADDING, top, PADDING + contentWidth, top + 2f, fillPaint)
                val cy = top + 18f + (height - 36f) / 2f
                metrics.forEachIndexed { i, m ->
                    val x = PADDING + i * column
                    drawMetricIcon(c, m.kind, x, cy - icon / 2f)
                    c.save()
                    c.translate(x + icon + 12f, cy - layouts[i].height / 2f)
                    layouts[i].draw(c)
                    c.restore()
                }
            }
        }

        private class Metric(val kind: Int, val value: Long)

        private fun iconPaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }

        /** Simple line icons drawn in a 40 x 40 box at ([x], [y]): reply, repost, like, views, bookmark. */
        private fun drawMetricIcon(c: Canvas, kind: Int, x: Float, y: Float) {
            val p = iconPaint(palette.muted, 3.6f)
            c.save()
            c.translate(x, y)
            when (kind) {
                0 -> {
                    c.drawRoundRect(RectF(4f, 6f, 36f, 28f), 9f, 9f, p)
                    c.drawPath(Path().apply { moveTo(13f, 28f); lineTo(13f, 36f); lineTo(22f, 28f) }, p)
                }
                1 -> {
                    c.drawPath(Path().apply { moveTo(7f, 20f); lineTo(7f, 14f); quadTo(7f, 9f, 12f, 9f); lineTo(32f, 9f) }, p)
                    c.drawPath(Path().apply { moveTo(27f, 4f); lineTo(32f, 9f); lineTo(27f, 14f) }, p)
                    c.drawPath(Path().apply { moveTo(33f, 20f); lineTo(33f, 26f); quadTo(33f, 31f, 28f, 31f); lineTo(8f, 31f) }, p)
                    c.drawPath(Path().apply { moveTo(13f, 26f); lineTo(8f, 31f); lineTo(13f, 36f) }, p)
                }
                2 -> c.drawPath(
                    Path().apply {
                        moveTo(20f, 35f)
                        cubicTo(1f, 22f, 5f, 5f, 20f, 13f)
                        cubicTo(35f, 5f, 39f, 22f, 20f, 35f)
                        close()
                    },
                    p,
                )
                3 -> {
                    p.strokeWidth = 5.5f
                    c.drawLine(9f, 34f, 9f, 22f, p)
                    c.drawLine(20f, 34f, 20f, 8f, p)
                    c.drawLine(31f, 34f, 31f, 16f, p)
                }
                else -> c.drawPath(
                    Path().apply {
                        moveTo(10f, 6f); lineTo(30f, 6f); lineTo(30f, 35f); lineTo(20f, 27f); lineTo(10f, 35f); close()
                    },
                    p,
                )
            }
            c.restore()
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
