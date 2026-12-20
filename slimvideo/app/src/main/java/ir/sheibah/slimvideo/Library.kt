package ir.sheibah.slimvideo

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import kotlin.math.abs

/** همه‌ی کار با MediaStore: ساخت نسخه‌ی فشرده، بررسی سلامت، حذف اصل و نهایی‌سازی. */
class Library(ctx: Context) {
    private val appCtx = ctx.applicationContext
    private val cr = appCtx.contentResolver

    sealed interface DelResult {
        data object Done : DelResult
        data object Failed : DelResult
        class NeedsUser(val sender: IntentSender) : DelResult
    }

    fun exists(uri: Uri): Boolean = try {
        cr.openFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (e: Exception) {
        false
    }

    /** خروجی باید قابل‌پخش، هم‌مدت با اصل و (در صورت وجود صدا در اصل) دارای صدا باشد. */
    fun verify(file: File, orig: VideoItem, hevc: Boolean): Boolean {
        if (!file.exists() || file.length() < 64 * 1024) return false
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(file.absolutePath)
            val dur = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: return false
            if (m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") return false
            val tolerance = maxOf(1500L, orig.durationMs / 50)
            if (abs(dur - orig.durationMs) > tolerance) return false

            val o = MediaMetadataRetriever()
            try {
                o.setDataSource(appCtx, orig.uri)
                val origHasAudio = o.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                val newHasAudio = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                if (origHasAudio && !newHasAudio) return false
            } finally {
                o.release()
            }

            if (!hevc) {
                // یک فریم از وسط ویدیو باید دیکود شود
                val frame: Bitmap? = m.getFrameAtTime(dur * 500L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame == null) return false
                frame.recycle()
            }
            return true
        } catch (e: Exception) {
            return false
        } finally {
            m.release()
        }
    }

    /**
     * نسخه‌ی فشرده را در همان پوشه‌ی اصل به‌صورت «در حال ساخت» (pending) می‌سازد؛
     * تا نهایی‌شدن در گالری دیده نمی‌شود و اصل دست‌نخورده می‌ماند.
     */
    fun importCompressed(file: File, orig: VideoItem): Uri? {
        val base = orig.name.substringBeforeLast('.', orig.name)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${base}_slim.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, orig.relativePath)
            if (orig.dateTaken > 0) put(MediaStore.Video.Media.DATE_TAKEN, orig.dateTaken)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Video.Media.getContentUri(orig.volume), values) ?: return null
        try {
            val out = cr.openOutputStream(uri, "w")
            if (out == null) {
                cr.delete(uri, null, null)
                return null
            }
            out.use { o -> file.inputStream().use { it.copyTo(o, 256 * 1024) } }
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            return null
        }
        return uri
    }

    /** pending را برمی‌دارد، (در صورت نیاز) نام را عوض می‌کند و تاریخ ضبط اصلی را برمی‌گرداند. */
    fun finalizeNew(uri: Uri, displayName: String?, dateTaken: Long): Boolean {
        try {
            val v = ContentValues().apply {
                if (displayName != null) put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            if (cr.update(uri, v, null, null) <= 0) return false
            if (dateTaken > 0) {
                repeat(3) {
                    if (queryTaken(uri) == dateTaken) return true
                    cr.update(
                        uri,
                        ContentValues().apply { put(MediaStore.Video.Media.DATE_TAKEN, dateTaken) },
                        null, null
                    )
                    Thread.sleep(250)
                }
            }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    private fun queryTaken(uri: Uri): Long = try {
        cr.query(uri, arrayOf(MediaStore.Video.Media.DATE_TAKEN), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        } ?: 0L
    } catch (e: Exception) {
        0L
    }

    /** حذف فایلی که خود برنامه ساخته؛ نیاز به تأیید کاربر ندارد. */
    fun deleteOwned(uri: Uri) {
        runCatching { cr.delete(uri, null, null) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun deleteRequestSender(uris: List<Uri>): IntentSender =
        MediaStore.createDeleteRequest(cr, uris).intentSender

    /** اندروید ۱۰: حذف تک‌به‌تک؛ در صورت نیاز، برگرداندن درخواست تأیید سیستم. */
    fun tryDelete(uri: Uri): DelResult = try {
        if (cr.delete(uri, null, null) > 0) DelResult.Done else DelResult.Failed
    } catch (e: RecoverableSecurityException) {
        DelResult.NeedsUser(e.userAction.actionIntent.intentSender)
    } catch (e: Exception) {
        DelResult.Failed
    }
}
