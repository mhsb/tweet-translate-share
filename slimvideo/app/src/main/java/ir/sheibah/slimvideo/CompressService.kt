package ir.sheibah.slimvideo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors

/**
 * صف فشرده‌سازی را یکی‌یکی اجرا می‌کند. Transformer روی نخ اصلی است (انکودر سخت‌افزاری
 * کار سنگین را انجام می‌دهد)؛ کپی و بررسی خروجی روی یک نخ جدا.
 */
class CompressService : Service() {

    companion object {
        private const val CH_PROGRESS = "progress"
        private const val CH_DONE = "done"
        private const val ID_PROGRESS = 11
        private const val ID_DONE = 12
        private const val ACTION_CANCEL = "ir.sheibah.slimvideo.CANCEL"

        @Volatile
        var running = false
            private set

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, CompressService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var engine: CompressEngine
    private lateinit var prefs: Prefs
    private lateinit var library: Library
    private lateinit var nm: NotificationManager
    private var wake: PowerManager.WakeLock? = null

    private var queue: List<Plan> = emptyList()
    private var idx = 0
    private var okCount = 0
    private var failCount = 0
    private var noGainCount = 0
    private var savedSoFar = 0L
    private var startedAt = 0L
    private var lastNotif = 0L
    private var message: String? = null
    private var cancelled = false
    private var encoding = false
    private var tempFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = CompressEngine(this)
        prefs = Prefs(this)
        library = Library(this)
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "پیشرفت فشرده‌سازی", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "پایان فشرده‌سازی", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelRun()
            if (!running) stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        val q = Hub.queue
        if (q.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        queue = q
        idx = 0
        okCount = 0; failCount = 0; noGainCount = 0
        savedSoFar = 0L
        message = null
        cancelled = false
        startedAt = SystemClock.elapsedRealtime()
        Hub.summary.value = null

        startForeground(
            ID_PROGRESS,
            buildNotif("آماده‌سازی…", "", 0),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        val pm = getSystemService(PowerManager::class.java)
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "slimvideo:compress").apply {
            acquire(6 * 60 * 60 * 1000L)
        }

        runNext()
        return START_NOT_STICKY
    }

    private fun runNext() {
        if (cancelled || idx >= queue.size) {
            finish(keepRemaining = false)
            return
        }

        if (!batteryOk()) {
            message = "باتری کم است. گوشی را شارژ کن و ادامه بده."
            finish(keepRemaining = true)
            return
        }

        if (isHot()) {
            publish(0f, "گوشی داغ شده؛ چند لحظه صبر می‌کنم تا خنک شود…")
            main.postDelayed({ runNext() }, 20_000)
            return
        }

        val plan = queue[idx]
        val need = (plan.estOutBytes * 2.2).toLong() + 80L * 1024 * 1024
        if (freeBytes() < need) {
            message = if (prefs.pending().isNotEmpty()) {
                "فضای گوشی برای ادامه کافی نیست. اول اصل‌ها را جایگزین کن تا فضا آزاد شود، بعد ادامه بده."
            } else {
                "فضای خالی گوشی برای فشرده‌سازی کافی نیست. چند فایل غیرضروری را پاک کن و دوباره امتحان کن."
            }
            finish(keepRemaining = true)
            return
        }

        val out = File(cacheDir, "slim_${plan.item.id}.mp4")
        if (out.exists()) out.delete()
        tempFile = out
        encoding = true
        publish(0f, null)

        try {
            engine.start(
                plan, out,
                onProgress = { p -> publish(p, null) },
                onFinish = { err -> onEncoded(plan, out, err) }
            )
        } catch (e: Exception) {
            onEncoded(plan, out, e)
        }
    }

    private fun onEncoded(plan: Plan, out: File, err: Throwable?) {
        encoding = false
        if (cancelled) {
            out.delete()
            finish(keepRemaining = false)
            return
        }
        if (err != null) {
            out.delete()
            failCount++
            idx++
            runNext()
            return
        }

        io.execute {
            val result = postProcess(plan, out)
            main.post {
                when (result) {
                    is Post.Ok -> {
                        okCount++
                        savedSoFar += (plan.item.size - result.newSize).coerceAtLeast(0)
                    }
                    Post.NoGain -> noGainCount++
                    Post.Fail -> failCount++
                }
                idx++
                runNext()
            }
        }
    }

    private sealed interface Post {
        class Ok(val newSize: Long) : Post
        data object NoGain : Post
        data object Fail : Post
    }

    private fun postProcess(plan: Plan, out: File): Post {
        try {
            val newSize = out.length()
            if (!library.verify(out, plan.item, plan.hevc)) return Post.Fail
            if (newSize > plan.item.size * 0.9) return Post.NoGain
            val uri = library.importCompressed(out, plan.item) ?: return Post.Fail
            prefs.addPending(
                Swap(
                    origUri = plan.item.uri.toString(),
                    newUri = uri.toString(),
                    origName = plan.item.name,
                    origSize = plan.item.size,
                    newSize = newSize,
                    dateTaken = plan.item.dateTaken,
                )
            )
            return Post.Ok(newSize)
        } catch (e: Exception) {
            return Post.Fail
        } finally {
            out.delete()
        }
    }

    private fun cancelRun() {
        if (!running) return
        cancelled = true
        if (encoding) {
            engine.cancel()
            tempFile?.delete()
            encoding = false
            finish(keepRemaining = false)
        }
        // اگر در مرحله‌ی کپی هستیم، بعد از پایان همان فایل حلقه متوقف می‌شود.
    }

    private fun finish(keepRemaining: Boolean) {
        val remaining = if (keepRemaining && !cancelled) queue.drop(idx) else emptyList()
        Hub.summary.value = Summary(
            done = okCount,
            failed = failCount,
            noGain = noGainCount,
            message = if (cancelled) "فشرده‌سازی لغو شد." else message,
            remaining = remaining,
        )
        Hub.run.value = RunState.Idle

        stopForeground(STOP_FOREGROUND_REMOVE)
        if (okCount > 0 && !cancelled) {
            nm.notify(
                ID_DONE,
                NotificationCompat.Builder(this, CH_DONE)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("فشرده‌سازی تمام شد")
                    .setContentText("${faInt(okCount)} ویدیو آماده‌ی جایگزینی است؛ برای آزاد شدن فضا تأیید کن.")
                    .setContentIntent(openAppIntent())
                    .setAutoCancel(true)
                    .build()
            )
        }
        releaseWake()
        running = false
        stopSelf()
    }

    private fun publish(fileProgress: Float, note: String?) {
        val plan = queue.getOrNull(idx) ?: return
        Hub.run.value = RunState.Running(
            index = idx,
            total = queue.size,
            name = plan.item.name,
            fileProgress = fileProgress,
            savedSoFar = savedSoFar,
            startedAt = startedAt,
            note = note,
        )
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotif > 1000 || note != null) {
            lastNotif = now
            nm.notify(
                ID_PROGRESS,
                buildNotif(
                    "فشرده‌سازی ${faInt(idx + 1)} از ${faInt(queue.size)}",
                    note ?: faDigits((fileProgress * 100).toInt().toString()) + "٪",
                    (fileProgress * 100).toInt()
                )
            )
        }
    }

    private fun buildNotif(title: String, text: String, progress: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, CompressService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "لغو", cancel)
            .build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun batteryOk(): Boolean {
        val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return true
        val level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        return charging || pct >= 15
    }

    private fun isHot(): Boolean = try {
        getSystemService(PowerManager::class.java).currentThermalStatus >=
            PowerManager.THERMAL_STATUS_SEVERE
    } catch (e: Exception) {
        false
    }

    private fun freeBytes(): Long = try {
        StatFs(cacheDir.path).availableBytes
    } catch (e: Exception) {
        Long.MAX_VALUE
    }

    private fun releaseWake() {
        wake?.let { if (it.isHeld) it.release() }
        wake = null
    }

    override fun onDestroy() {
        super.onDestroy()
        if (running) {
            engine.cancel()
            tempFile?.delete()
            Hub.run.value = RunState.Idle
            running = false
        }
        releaseWake()
        io.shutdown()
    }
}
