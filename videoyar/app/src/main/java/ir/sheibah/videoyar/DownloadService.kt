package ir.sheibah.videoyar

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Downloads one video at a time, in the background. */
class DownloadService : Service() {

    private class Job(val number: Int, val url: String, val selector: String, val sort: String?, val send: Boolean) {
        val processId = "download-$number"
        @Volatile var cancelled = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val pending = AtomicInteger(0)
    @Volatile private var current: Job? = null

    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(PROGRESS, "پیشرفت دانلود", NotificationManager.IMPORTANCE_LOW)
        )
        notifications.createNotificationChannel(
            NotificationChannel(DONE, "پایان دانلود", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            current?.let {
                it.cancelled = true
                YoutubeDL.getInstance().destroyProcessById(it.processId)
            }
            if (pending.get() == 0) stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        startForeground(PROGRESS_ID, progress("در صف دانلود", -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (url == null) {
            if (pending.get() == 0) stopSelf()
            return START_NOT_STICKY
        }

        val job = Job(
            number = nextNumber(),
            url = url,
            selector = intent.getStringExtra(EXTRA_SELECTOR) ?: "bv*+ba/b",
            sort = intent.getStringExtra(EXTRA_SORT),
            send = intent.getBooleanExtra(EXTRA_SEND, false),
        )
        pending.incrementAndGet()
        scope.launch {
            mutex.withLock {
                current = job
                try {
                    run(job)
                } finally {
                    current = null
                    if (pending.decrementAndGet() == 0) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        Engine.updateIfOlderThan(this@DownloadService, 7)
                        if (pending.get() == 0) stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun run(job: Job) {
        val dir = File(cacheDir, job.processId + "-" + System.currentTimeMillis())
        dir.mkdirs()
        try {
            Engine.init(this)
            notifications.notify(PROGRESS_ID, progress("در حال دانلود", 0))

            var shown = -1
            fun download(info: File?) {
                // With saved info, yt-dlp starts downloading at once instead of reading the page again.
                val request = if (info != null) YoutubeDLRequest(emptyList<String>()) else YoutubeDLRequest(job.url)
                if (info != null) request.addOption("--load-info-json", info.absolutePath)
                Engine.speedOptions(this, request)
                request.addOption("-f", job.selector)
                job.sort?.let { request.addOption("-S", it) }
                request.addOption("--no-playlist")
                request.addOption("--playlist-items", "1-4")
                request.addOption("--merge-output-format", "mp4")
                request.addOption("--remux-video", "mp4")
                request.addOption("--no-mtime")
                request.addOption("--socket-timeout", "20")
                request.addOption("--concurrent-fragments", "4")
                request.addOption("-o", File(dir, "bez2gushi_%(id).40B.%(ext)s").absolutePath)
                YoutubeDL.getInstance().execute(request, job.processId, { percent, _, _ ->
                    val p = percent.toInt()
                    if (p != shown && !job.cancelled) {
                        shown = p
                        notifications.notify(PROGRESS_ID, progress("در حال دانلود", p))
                    }
                })
            }

            // Video links expire, so only recent info is reused; if it fails, start from the link.
            val info = Engine.infoFile(this, job.url)
                .takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < 30 * 60 * 1000 }
            if (info == null) {
                download(null)
            } else {
                try {
                    download(info)
                } catch (e: Exception) {
                    if (job.cancelled) throw e
                    info.delete()
                    dir.listFiles()?.forEach { it.delete() }
                    download(null)
                }
            }
            if (job.cancelled) return

            val files = dir.listFiles().orEmpty()
                .filter { it.isFile && it.extension.lowercase() in VIDEO_EXTENSIONS }
                .sortedBy { it.name }
            check(files.isNotEmpty()) { "فایلی دانلود نشد" }
            finished(job, files.map { save(it) })
        } catch (e: Exception) {
            if (!job.cancelled) failed(job, e)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Copies the file to Movies/bez2gushi so it shows up in the gallery. */
    private fun save(file: File): Uri {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "video/mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/bez2gushi")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)) {
            "ذخیره در گالری ناموفق بود"
        }
        try {
            checkNotNull(contentResolver.openOutputStream(uri)).use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun finished(job: Job, uris: List<Uri>) {
        val open = if (job.send) eitaaIntent(this, uris) else viewIntent(uris.first())
        val tap = PendingIntent.getActivity(
            this, job.number, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (job.send) "فیلم آماده‌ی ارسال است" else "فیلم در گالری ذخیره شد")
            .setContentText(if (job.send) "بزنید تا ایتا باز شود" else "بزنید تا پخش شود")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        notifications.notify(DONE_ID + job.number, notification)

        // Android only allows opening another app from the background with this permission.
        if (job.send && Settings.canDrawOverlays(this)) {
            try {
                startActivity(open)
                notifications.cancel(DONE_ID + job.number)
            } catch (e: Exception) {
                // The notification stays, so the user can tap it.
            }
        }
    }

    private fun failed(job: Job, error: Exception) {
        val retry = Intent(this, ShareActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, job.url)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(
            this, job.number, retry, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val message = friendlyError(error)
        notifications.notify(
            DONE_ID + job.number,
            Notification.Builder(this, DONE)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("دانلود ناموفق بود (برای تلاش دوباره بزنید)")
                .setContentText(message)
                .setStyle(Notification.BigTextStyle().bigText(message))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun progress(title: String, percent: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE
        )
        val waiting = pending.get() - 1
        return Notification.Builder(this, PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (waiting > 0) "$waiting فیلم دیگر در صف" else "")
            .setProgress(100, percent.coerceIn(0, 100), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "لغو", cancel).build())
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        current?.let { YoutubeDL.getInstance().destroyProcessById(it.processId) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PROGRESS = "progress"
        private const val DONE = "done"
        private const val PROGRESS_ID = 1
        private const val DONE_ID = 1000
        private const val ACTION_CANCEL = "cancel"
        private const val EXTRA_URL = "url"
        private const val EXTRA_SELECTOR = "selector"
        private const val EXTRA_SORT = "sort"
        private const val EXTRA_SEND = "send"
        private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov", "m4v")
        private val counter = AtomicInteger((System.currentTimeMillis() % 100000).toInt())

        private fun nextNumber() = counter.incrementAndGet()

        fun start(context: Context, url: String, quality: Quality, send: Boolean) {
            context.startForegroundService(
                Intent(context, DownloadService::class.java)
                    .putExtra(EXTRA_URL, url)
                    .putExtra(EXTRA_SELECTOR, quality.selector)
                    .putExtra(EXTRA_SORT, quality.sort)
                    .putExtra(EXTRA_SEND, send)
            )
        }
    }
}
