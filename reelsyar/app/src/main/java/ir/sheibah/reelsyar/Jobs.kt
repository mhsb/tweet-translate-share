package ir.sheibah.reelsyar

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** کارهای طولانی، مستقل از صفحه‌ی باز. ویدیوها به نوبت پردازش می‌شوند. */
object Jobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Mutex()
    private val running = HashMap<String, Job>()
    val status = mutableStateMapOf<String, String>()
    val errors = mutableStateMapOf<String, String>()

    fun busy(id: String) = status.containsKey(id)

    fun cancel(id: String) { running[id]?.cancel() }

    private fun start(id: String, block: suspend () -> Unit) {
        if (busy(id)) return
        errors.remove(id)
        status[id] = "در صف…"
        running[id] = scope.launch {
            try {
                queue.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[id] = e.message ?: e.javaClass.simpleName
            } finally {
                status.remove(id)
                running.remove(id)
            }
        }
    }

    fun transcribe(context: Context, s: Settings, id: String) = start(id) {
        val app = context.applicationContext
        val p = Repo.get(id) ?: return@start
        status[id] = "استخراج صدا…"
        val wav = File(app.cacheDir, "$id.wav")
        val subs = try {
            withContext(Dispatchers.IO) {
                Audio.extractWav(app, Uri.parse(p.source), p.trimStartMs, p.trimEndMs, wav) { ensureActive() }
                status[id] = "تبدیل گفتار به متن…"
                Ai.transcribe(s, wav, p.trimEndMs - p.trimStartMs)
            }
        } finally {
            wav.delete()
        }
        Repo.update(id) { q ->
            q.copy(subs = subs.map { it.copy(startMs = it.startMs + p.trimStartMs, endMs = it.endMs + p.trimStartMs) })
        }
        suggest(s, id)
    }

    fun captions(s: Settings, id: String) = start(id) { suggest(s, id) }

    private suspend fun suggest(s: Settings, id: String) {
        val p = Repo.get(id) ?: return
        val text = p.subs.joinToString(" ") { it.text }
        check(text.isNotBlank()) { "اول زیرنویس را بسازید" }
        status[id] = "پیشنهاد کپشن…"
        val list = withContext(Dispatchers.IO) { Ai.captions(s, text) }
        Repo.update(id) { it.copy(suggestions = list, caption = it.caption.ifBlank { list.firstOrNull().orEmpty() }) }
    }

    fun export(context: Context, s: Settings, id: String) = start(id) {
        val p = Repo.get(id) ?: return@start
        status[id] = "ساخت ویدیو…"
        val uri = Exporter.export(context.applicationContext, p, s) { status[id] = "ساخت ویدیو… $it٪" }
        Repo.update(id) { it.copy(output = uri.toString(), published = false) }
    }
}
