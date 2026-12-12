package ir.sheibah.tweettranslateshare.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.sheibah.tweettranslateshare.MainActivity
import ir.sheibah.tweettranslateshare.R
import ir.sheibah.tweettranslateshare.ShareReceiverActivity
import ir.sheibah.tweettranslateshare.viewmodel.Step

/**
 * Quick mode shows ONE notification that is replaced at every step (same id), so the shade never
 * fills up: fetching, translating, rendering, then "ready" (or an error).
 */
class Notifier(private val context: Context) {

    companion object {
        private const val ID = 4201
        private const val CH_PROGRESS = "progress"
        private const val CH_RESULT = "result"
    }

    private val manager = NotificationManagerCompat.from(context)

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            val system = context.getSystemService(NotificationManager::class.java)
            system.createNotificationChannel(
                NotificationChannel(CH_PROGRESS, "پیشرفت ترجمه و ساخت کارت", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "وضعیت مرحله‌به‌مرحلهٔ حالت سرعتی"
                    setShowBadge(false)
                },
            )
            system.createNotificationChannel(
                NotificationChannel(CH_RESULT, "نتیجه", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "آماده شدن کارت یا خطا"
                },
            )
        }
    }

    private fun canPost(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun post(notification: Notification) {
        if (!canPost()) return
        try {
            manager.notify(ID, notification)
        } catch (_: SecurityException) {
            // Notifications are blocked; the flow itself does not depend on them.
        }
    }

    private fun base(channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("فرامرزیار")
            .setShowWhen(false)

    fun progress(step: Step) {
        val (number, text) = when (step) {
            Step.FETCHING -> 1 to "در حال دریافت توییت…"
            Step.TRANSLATING -> 2 to "در حال ترجمه…"
            Step.RENDERING -> 3 to "در حال ساخت کارت…"
        }
        post(
            base(CH_PROGRESS)
                .setContentText(text)
                .setProgress(3, number, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .build(),
        )
    }

    fun waitingForManual() {
        post(
            base(CH_PROGRESS)
                .setContentText("در انتظار ترجمهٔ دستی…")
                .setProgress(0, 0, true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    /** Shown only when the share sheet could not be opened right away (app not in the foreground). */
    fun ready() {
        val intent = Intent(context, ShareReceiverActivity::class.java)
            .setAction(ShareReceiverActivity.ACTION_OPEN_READY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        post(
            base(CH_RESULT)
                .setContentTitle("کارت آماده است")
                .setContentText("برای ارسال به ایتا ضربه بزنید")
                .setContentIntent(pending(intent))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    /** Tapping opens the full app and retries the same tweet there. */
    fun error(message: String, tweetInput: String) {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, tweetInput)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val firstLine = message.lineSequence().firstOrNull().orEmpty().take(140)
        post(
            base(CH_RESULT)
                .setContentTitle("مشکلی پیش آمد")
                .setContentText(firstLine)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message.take(400)))
                .setContentIntent(pending(intent))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    fun cancel() {
        manager.cancel(ID)
    }

    private fun pending(intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
