package ir.inarobeg.app

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import java.util.concurrent.TimeUnit

object AppState {
    @Volatile
    var foreground = false
}

/**
 * Notifications without Google push: a periodic background check (Android allows at best every
 * ~15 minutes) that compares the server with what the app saw last.
 */
object Notify {
    private const val CHANNEL = "inaro_updates"
    private const val WORK = "inaro-notify"

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<NotifyWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, id: Int, title: String, text: String) {
        if (!canPost(ctx)) return
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "به‌روزرسانی لیست‌ها", NotificationManager.IMPORTANCE_DEFAULT)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

class NotifyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val p = ctx.getSharedPreferences("inaro", Context.MODE_PRIVATE)
        if (!p.getBoolean("notify", false)) return Result.success()
        val tok = p.getString("token", null) ?: return Result.success()
        val me = p.getString("uid", null) ?: return Result.success()
        if (AppState.foreground || !Notify.canPost(ctx)) return Result.success()
        Api.token = tok
        try {
            val ls = Api.select("lists")
            for (i in 0 until ls.length()) {
                try {
                    check(ctx, p, me, parseList(ls.getJSONObject(i)))
                } catch (e: ApiException) {
                    if (e.code == "network") return Result.success()
                }
            }
        } catch (e: Exception) {
            // try again at the next period
        }
        return Result.success()
    }

    private suspend fun check(ctx: Context, p: android.content.SharedPreferences, me: String, l: ListInfo) {
        var names: Map<String, String>? = null
        suspend fun nameOf(id: String): String {
            if (names == null) {
                val r = Api.rpc("list_member_info", obj("lid" to l.id)) as? JSONArray
                val map = HashMap<String, String>()
                if (r != null) for (i in 0 until r.length()) {
                    val m = parseMember(r.getJSONObject(i))
                    map[m.id] = m.name
                }
                names = map
            }
            return names?.get(id) ?: "یکی از اعضا"
        }

        // chat
        val ma = Api.select("list_messages", flt(Triple("list_id", "eq", l.id)), order = listOf("id" to false), limit = 20)
        val msgs = (0 until ma.length()).map { parseMsg(ma.getJSONObject(it)) }
        val maxId = msgs.maxOfOrNull { it.id } ?: 0L
        val mk = "n_msg_${l.id}"
        val last = p.getLong(mk, -1L)
        if (last >= 0) {
            val fresh = msgs.filter { it.id > last && it.userId != me }.sortedBy { it.id }
            if (fresh.isNotEmpty()) {
                val m = fresh.last()
                val text = if (fresh.size > 1) "${faDigits(fresh.size.toString())} پیام جدید؛ آخری: ${m.body}" else m.body
                Notify.show(ctx, (l.id * 10 + 1).toInt(), "${nameOf(m.userId)} در «${l.name}»", text)
            }
        }
        if (maxId > last) p.edit().putLong(mk, maxId).apply()

        // items added by others
        val ia = Api.select("items", flt(Triple("list_id", "eq", l.id), Triple("in_list", "eq", true)))
        val its = (0 until ia.length()).map { parseItem(ia.getJSONObject(it)) }
        val ik = "n_items_${l.id}"
        val old = p.getStringSet(ik, null)
        if (old != null) {
            val fresh = its.filter { it.id.toString() !in old && !it.checked && it.addedBy != null && it.addedBy != me }
            if (fresh.isNotEmpty()) {
                val who = nameOf(fresh.first().addedBy ?: "")
                val list = fresh.take(4).joinToString("، ") { it.name } + if (fresh.size > 4) "…" else ""
                Notify.show(ctx, (l.id * 10 + 2).toInt(), "$who به «${l.name}» افزود", list)
            }
        }
        p.edit().putStringSet(ik, its.map { it.id.toString() }.toSet()).apply()
    }
}
