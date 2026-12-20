package ir.sheibah.slimvideo

import android.content.ContentUris
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.provider.MediaStore
import android.provider.MediaStore.Video.Media as VM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VideoScanner(private val ctx: Context) {

    private class Row(
        val id: Long,
        val volume: String,
        val name: String,
        val size: Long,
        val durationMs: Long,
        val taken: Long,
        val path: String,
    )

    private class Info(val mime: String, val fps: Float, val w: Int, val h: Int)

    /** ویدیوهای پوشه‌ی دوربین (یا کل DCIM) با حجم حداقل MIN_SIZE، همراه با مشخصات فنی. */
    suspend fun scan(allDcim: Boolean, onProgress: (done: Int, total: Int) -> Unit): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val proj = arrayOf(
                VM._ID, VM.DISPLAY_NAME, VM.SIZE, VM.DURATION, VM.DATE_TAKEN,
                VM.DATE_MODIFIED, VM.RELATIVE_PATH, VM.VOLUME_NAME,
            )
            val selection = "${VM.RELATIVE_PATH} LIKE ? AND ${VM.SIZE} >= ? AND ${VM.DURATION} > 0"
            val args = arrayOf(if (allDcim) "DCIM/%" else "DCIM/Camera%", Planner.MIN_SIZE.toString())

            val rows = ArrayList<Row>()
            ctx.contentResolver.query(
                VM.EXTERNAL_CONTENT_URI, proj, selection, args, "${VM.SIZE} DESC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(VM._ID)
                val iName = c.getColumnIndexOrThrow(VM.DISPLAY_NAME)
                val iSize = c.getColumnIndexOrThrow(VM.SIZE)
                val iDur = c.getColumnIndexOrThrow(VM.DURATION)
                val iTaken = c.getColumnIndexOrThrow(VM.DATE_TAKEN)
                val iMod = c.getColumnIndexOrThrow(VM.DATE_MODIFIED)
                val iPath = c.getColumnIndexOrThrow(VM.RELATIVE_PATH)
                val iVol = c.getColumnIndexOrThrow(VM.VOLUME_NAME)
                while (c.moveToNext()) {
                    var taken = c.getLong(iTaken)
                    if (taken <= 0) taken = c.getLong(iMod) * 1000
                    rows += Row(
                        id = c.getLong(iId),
                        volume = c.getString(iVol) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY,
                        name = c.getString(iName) ?: "video",
                        size = c.getLong(iSize),
                        durationMs = c.getLong(iDur),
                        taken = taken,
                        path = c.getString(iPath) ?: "DCIM/Camera/",
                    )
                }
            }

            val out = ArrayList<VideoItem>(rows.size)
            rows.forEachIndexed { i, r ->
                onProgress(i, rows.size)
                val uri = ContentUris.withAppendedId(VM.getContentUri(r.volume), r.id)
                val info = analyze(uri)
                if (info != null) {
                    out += VideoItem(
                        id = r.id,
                        uri = uri,
                        volume = r.volume,
                        name = r.name,
                        size = r.size,
                        durationMs = r.durationMs,
                        width = info.w,
                        height = info.h,
                        fps = info.fps,
                        codec = info.mime,
                        dateTaken = r.taken,
                        relativePath = r.path,
                    )
                }
            }
            onProgress(rows.size, rows.size)
            out
        }

    private fun analyze(uri: android.net.Uri): Info? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                var w = f.getInteger(MediaFormat.KEY_WIDTH)
                var h = f.getInteger(MediaFormat.KEY_HEIGHT)
                val rot = if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0
                if (rot == 90 || rot == 270) {
                    val t = w; w = h; h = t
                }
                return Info(mime, readFps(f), w, h)
            }
        } catch (e: Exception) {
            // فایل خراب یا غیرقابل‌خواندن؛ نادیده گرفته می‌شود
        } finally {
            ex.release()
        }
        return null
    }

    private fun readFps(f: MediaFormat): Float {
        if (!f.containsKey(MediaFormat.KEY_FRAME_RATE)) return 30f
        return try {
            f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
        } catch (e: Exception) {
            try {
                f.getFloat(MediaFormat.KEY_FRAME_RATE)
            } catch (e2: Exception) {
                30f
            }
        }
    }
}
