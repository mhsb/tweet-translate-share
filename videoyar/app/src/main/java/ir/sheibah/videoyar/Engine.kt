package ir.sheibah.videoyar

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** One quality button. */
data class Quality(
    val res: Int,          // 0 = unknown, "best"
    val selector: String,  // yt-dlp -f value
    val sort: String?,     // yt-dlp -S value (only for posts with several videos)
    val bytes: Long,       // 0 = unknown
    val exact: Boolean,
)

/** Shown at once, before the real sizes are known. */
val PRESETS = listOf(1080, 720, 480, 360).map {
    Quality(it, "bv*+ba/b", "res:$it,vcodec:h264,acodec:m4a", 0, false)
}

/** Wrapper around yt-dlp. All public functions block on an IO thread. */
object Engine {
    private const val DAY = 24L * 60 * 60 * 1000
    private val initLock = Any()
    private val updateLock = Any()
    private var ready = false
    private var triedFirstUpdate = false

    private fun prefs(context: Context) = context.getSharedPreferences("engine", Context.MODE_PRIVATE)

    fun lastUpdate(context: Context): Long = prefs(context).getLong("updated", 0L)

    /** Where the result of the last lookup of [url] is kept, so the download need not repeat it. */
    fun infoFile(context: Context, url: String) = File(context.cacheDir, "info-${url.hashCode()}.json")

    /** Keeps yt-dlp's solved YouTube player data between runs (much faster the next time). */
    fun speedOptions(context: Context, request: YoutubeDLRequest) {
        request.addOption("--cache-dir", File(context.cacheDir, "ytdlp").absolutePath)
        request.addOption("--extractor-args", "youtube:skip=hls,dash,translated_subs")
    }

    fun init(context: Context) = synchronized(initLock) {
        if (!ready) {
            YoutubeDL.getInstance().init(context.applicationContext)
            FFmpeg.getInstance().init(context.applicationContext)
            ready = true
        }
    }

    /** Downloads the newest yt-dlp from GitHub. Returns false if it could not. */
    fun update(context: Context): Boolean = synchronized(updateLock) {
        try {
            init(context)
            YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext)
            prefs(context).edit().putLong("updated", System.currentTimeMillis()).apply()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun updateIfOlderThan(context: Context, days: Int) {
        if (System.currentTimeMillis() - lastUpdate(context) > days * DAY) update(context)
    }

    fun version(context: Context): String = try {
        init(context)
        YoutubeDL.getInstance().versionName(context.applicationContext) ?: "نسخه‌ی همراه برنامه"
    } catch (e: Exception) {
        "نامشخص"
    }

    suspend fun qualities(
        context: Context,
        url: String,
        processId: String,
        onStatus: (String) -> Unit,
    ): List<Quality> = withContext(Dispatchers.IO) {
        onStatus("آماده‌سازی موتور…")
        init(context)
        // The bundled yt-dlp is old, so update once before the very first use.
        if (lastUpdate(context) == 0L && !triedFirstUpdate) {
            triedFirstUpdate = true
            onStatus("به‌روزرسانی موتور (فقط بار اول)…")
            update(context)
        }
        onStatus("دریافت کیفیت‌ها…")
        val json = try {
            dump(context, url, processId)
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: Exception) {
            // Sites change often: update the engine and try once more.
            if (System.currentTimeMillis() - lastUpdate(context) < DAY) throw e
            onStatus("به‌روزرسانی موتور و تلاش دوباره…")
            if (!update(context)) throw e
            dump(context, url, processId)
        }
        infoFile(context, url).writeText(json.toString())
        parse(json)
    }

    private fun dump(context: Context, url: String, processId: String): JSONObject {
        val request = YoutubeDLRequest(url)
        speedOptions(context, request)
        request.addOption("--dump-single-json")
        request.addOption("--no-check-formats")
        request.addOption("--no-playlist")
        request.addOption("--playlist-items", "1-4")
        request.addOption("--socket-timeout", "20")
        val out = YoutubeDL.getInstance().execute(request, processId, { _, _, _ -> }).out
        return JSONObject(out.substring(out.indexOf('{')))
    }

    // ---- parsing ----

    private class Format(o: JSONObject, duration: Double) {
        val id = o.text("format_id")
        val vcodec = o.text("vcodec")
        val acodec = o.text("acodec")
        val ext = o.text("ext")
        val protocol = o.text("protocol")
        val res: Int
        val tbr = o.optDouble("tbr", 0.0).let { if (it.isNaN()) 0.0 else it }
        val language = o.optInt("language_preference", 0)
        val bytes: Long
        val exact: Boolean

        init {
            val w = o.optInt("width", 0)
            val h = o.optInt("height", 0)
            res = if (w > 0 && h > 0) minOf(w, h) else h
            val size = o.optLong("filesize", 0L)
            val approx = o.optLong("filesize_approx", 0L)
            bytes = when {
                size > 0 -> size
                approx > 0 -> approx
                else -> (tbr * 1000 / 8 * duration).toLong()
            }
            exact = size > 0
        }

        val isAudioOnly get() = vcodec == "none" && acodec != "none"
        val isVideo get() = vcodec != "none" && ext != "mhtml" && id.isNotEmpty()
        val h264 get() = vcodec.startsWith("avc") || vcodec.startsWith("h264")
        val direct get() = protocol.startsWith("http") && !protocol.contains("dash")
    }

    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

    private fun videoQualities(entry: JSONObject): List<Quality> {
        val duration = entry.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
        val array = entry.optJSONArray("formats") ?: return emptyList()
        val formats = (0 until array.length()).map { Format(array.getJSONObject(it), duration) }

        val audio = formats.filter { it.isAudioOnly }.maxWithOrNull(
            compareBy<Format>({ it.language }, { if (it.ext == "m4a") 1 else 0 }, { it.tbr })
        )

        return formats.filter { it.isVideo && it.res > 0 }
            .groupBy { it.res }
            .map { (res, list) ->
                val best = list.maxWith(
                    compareBy<Format>({ if (it.direct) 1 else 0 }, { if (it.h264) 1 else 0 }, { it.tbr })
                )
                val needsAudio = best.acodec == "none" && audio != null
                val bytes = when {
                    best.bytes <= 0 -> 0L
                    needsAudio -> best.bytes + audio!!.bytes
                    else -> best.bytes
                }
                val selector = if (needsAudio) "${best.id}+${audio!!.id}/b" else "${best.id}/b"
                Quality(res, selector, null, bytes, best.exact && (!needsAudio || audio!!.exact))
            }
            .sortedByDescending { it.res }
    }

    private fun parse(json: JSONObject): List<Quality> {
        val entries = json.optJSONArray("entries")
        val videos = if (entries == null) {
            listOf(json)
        } else {
            (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
        }
        if (videos.isEmpty()) throw IllegalStateException("No video formats found")

        val perVideo = videos.map { videoQualities(it) }
        val first = perVideo.first()
        if (first.isEmpty()) return listOf(Quality(0, "bv*+ba/b", null, 0, false))

        val result = if (videos.size == 1) {
            first
        } else {
            // Several videos in one post: one button per resolution, total size of all of them.
            first.map { q ->
                val sizes = perVideo.map { list ->
                    (list.firstOrNull { it.res <= q.res } ?: list.lastOrNull())?.bytes ?: 0L
                }
                val total = if (sizes.any { it <= 0 }) 0L else sizes.sum()
                Quality(q.res, "bv*+ba/b", "res:${q.res},vcodec:h264,acodec:m4a", total, false)
            }
        }
        // Hide the tiny ones when there are better choices.
        val useful = result.filter { it.res >= 240 }.ifEmpty { result }
        return useful.take(6)
    }
}
