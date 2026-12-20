package ir.sheibah.slimvideo

import android.Manifest
import android.app.Application
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val prefs = Prefs(ctx)
    private val library = Library(ctx)
    private val scanner = VideoScanner(ctx)

    var hasPermission by mutableStateOf(false); private set
    var scanning by mutableStateOf(false); private set
    var scanDone by mutableIntStateOf(0); private set
    var scanTotal by mutableIntStateOf(0); private set

    private var items: List<VideoItem> = emptyList()
    var plans by mutableStateOf<List<Plan>>(emptyList()); private set
    var optimalCount by mutableIntStateOf(0); private set
    var selected by mutableStateOf<Set<Long>>(emptySet()); private set
    var sortKey by mutableStateOf(SortKey.SIZE); private set
    var sortAsc by mutableStateOf(false); private set

    var profile by mutableStateOf(prefs.profile); private set
    var useHevc by mutableStateOf(prefs.useHevc && Encoders.hasHevc); private set
    var scanAll by mutableStateOf(prefs.scanAllDcim); private set
    var totalSaved by mutableLongStateOf(prefs.totalSaved); private set

    var pending by mutableStateOf<List<Swap>>(emptyList()); private set
    var busyFinalizing by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)

    /** درخواست‌های تأیید حذف که اکتیویتی باید اجرا کند. */
    val deleteRequests = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)

    private var lastScan = 0L

    // ---------- مجوز و اسکن ----------

    fun checkPermission() {
        val perm = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        hasPermission = ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun onResume() {
        checkPermission()
        pending = prefs.pending()
        totalSaved = prefs.totalSaved
        val stale = SystemClock.elapsedRealtime() - lastScan > 60_000
        if (hasPermission && (items.isEmpty() || stale)) refresh()
    }

    fun onPermissionResult() {
        checkPermission()
        if (hasPermission) refresh()
    }

    fun onRunFinished() {
        pending = prefs.pending()
        totalSaved = prefs.totalSaved
    }

    fun refresh() {
        if (!hasPermission || scanning || Hub.run.value is RunState.Running) return
        scanning = true
        scanDone = 0
        scanTotal = 0
        viewModelScope.launch {
            val list = try {
                scanner.scan(scanAll) { d, t ->
                    scanDone = d
                    scanTotal = t
                }
            } catch (e: Exception) {
                emptyList()
            }
            items = list
            lastScan = SystemClock.elapsedRealtime()
            scanning = false
            recompute()
        }
    }

    private fun sorted(l: List<Plan>): List<Plan> {
        val asc = when (sortKey) {
            SortKey.SIZE -> l.sortedBy { it.item.size }
            SortKey.DATE -> l.sortedBy { it.item.dateTaken }
        }
        return if (sortAsc) asc else asc.reversed()
    }

    /** انتخاب دوباره‌ی همان معیار، جهت را برعکس می‌کند. */
    fun setSort(k: SortKey) {
        if (k == sortKey) {
            sortAsc = !sortAsc
        } else {
            sortKey = k
            sortAsc = false
        }
        plans = sorted(plans)
    }

    private fun recompute() {
        val candidates = items
            .map { Planner.plan(it, profile, useHevc) }
            .filter { it.isCandidate }
        plans = sorted(candidates)
        optimalCount = items.size - candidates.size
        selected = candidates.map { it.item.id }.toSet()
    }

    // ---------- انتخاب‌ها و تنظیمات ----------

    fun chooseProfile(p: Profile) {
        profile = p
        prefs.profile = p
        recompute()
    }

    fun setHevc(v: Boolean) {
        useHevc = v && Encoders.hasHevc
        prefs.useHevc = useHevc
        recompute()
    }

    fun changeScanAll(v: Boolean) {
        scanAll = v
        prefs.scanAllDcim = v
        lastScan = 0
        refresh()
    }

    fun toggle(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }

    fun selectAll(all: Boolean) {
        selected = if (all) plans.map { it.item.id }.toSet() else emptySet()
    }

    // ---------- اجرا ----------

    fun startCompression() {
        val q = plans.filter { it.item.id in selected }
        if (q.isEmpty()) return
        launchQueue(q)
    }

    fun continueRemaining() {
        val rest = Hub.summary.value?.remaining ?: return
        if (rest.isEmpty()) return
        launchQueue(rest)
    }

    private fun launchQueue(q: List<Plan>) {
        message = null
        Hub.queue = q
        Hub.summary.value = null
        Hub.run.value = RunState.Running(
            0, q.size, q[0].item.name, 0f, 0L, SystemClock.elapsedRealtime(), null
        )
        try {
            CompressService.start(ctx)
        } catch (e: Exception) {
            Hub.run.value = RunState.Idle
            message = "شروع فشرده‌سازی ممکن نشد. برنامه را باز نگه دار و دوباره امتحان کن."
        }
    }

    fun cancelRun() {
        ctx.startService(
            android.content.Intent(ctx, CompressService::class.java)
                .setAction("ir.sheibah.slimvideo.CANCEL")
        )
    }

    fun dismissSummary() {
        Hub.summary.value = null
        lastScan = 0
        refresh()
    }

    // ---------- نهایی‌سازی: جایگزینی اصل‌ها ----------

    private val legacyQueue = ArrayDeque<Swap>()
    private val legacyDeleted = mutableListOf<Swap>()
    private var legacyCurrent: Swap? = null

    fun replaceOriginals() {
        val list = prefs.pending()
        if (list.isEmpty() || busyFinalizing) return
        busyFinalizing = true
        message = null
        viewModelScope.launch {
            val (existing, gone) = withContext(Dispatchers.IO) {
                list.partition { library.exists(Uri.parse(it.origUri)) }
            }
            if (existing.isEmpty()) {
                completeSwaps(gone)
                return@launch
            }
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    val sender = library.deleteRequestSender(existing.map { Uri.parse(it.origUri) })
                    deleteRequests.emit(sender)
                } catch (e: Exception) {
                    busyFinalizing = false
                    message = "درخواست حذف ساخته نشد."
                }
            } else {
                legacyQueue.clear()
                legacyDeleted.clear()
                legacyQueue.addAll(existing)
                legacyDeleted.addAll(gone)
                legacyNext()
            }
        }
    }

    fun onDeleteResult(ok: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            if (ok) {
                viewModelScope.launch { completeSwaps(prefs.pending()) }
            } else {
                busyFinalizing = false
                message = "حذف تأیید نشد؛ هیچ فایلی تغییر نکرد."
            }
        } else {
            val s = legacyCurrent
            legacyCurrent = null
            viewModelScope.launch {
                if (ok && s != null) {
                    val r = withContext(Dispatchers.IO) { library.tryDelete(Uri.parse(s.origUri)) }
                    if (r is Library.DelResult.Done) legacyDeleted += s
                }
                legacyNext()
            }
        }
    }

    private fun legacyNext() {
        viewModelScope.launch {
            while (true) {
                val s = legacyQueue.removeFirstOrNull() ?: break
                val r = withContext(Dispatchers.IO) { library.tryDelete(Uri.parse(s.origUri)) }
                when (r) {
                    is Library.DelResult.Done -> legacyDeleted += s
                    is Library.DelResult.NeedsUser -> {
                        legacyCurrent = s
                        deleteRequests.emit(r.sender)
                        return@launch
                    }
                    Library.DelResult.Failed -> Unit
                }
            }
            val done = legacyDeleted.toList()
            legacyDeleted.clear()
            completeSwaps(done)
        }
    }

    /** برای swapهایی که اصلشان حذف شده: نام اصلی را به نسخه‌ی فشرده می‌دهد. */
    private suspend fun completeSwaps(done: List<Swap>) {
        var freed = 0L
        withContext(Dispatchers.IO) {
            done.forEach { s ->
                val base = s.origName.substringBeforeLast('.', s.origName)
                if (library.finalizeNew(Uri.parse(s.newUri), "$base.mp4", s.dateTaken)) {
                    freed += (s.origSize - s.newSize).coerceAtLeast(0)
                }
            }
            val doneUris = done.map { it.newUri }.toSet()
            prefs.setPending(prefs.pending().filter { it.newUri !in doneUris })
            prefs.totalSaved = prefs.totalSaved + freed
        }
        busyFinalizing = false
        pending = prefs.pending()
        totalSaved = prefs.totalSaved
        message = if (freed > 0) "${faSize(freed)} فضا آزاد شد." else null
        afterFinalize()
    }

    /** هر دو نسخه (اصل و فشرده) کنار هم بمانند. */
    fun keepBoth() {
        if (busyFinalizing) return
        busyFinalizing = true
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                prefs.pending().forEach { library.finalizeNew(Uri.parse(it.newUri), null, it.dateTaken) }
                prefs.setPending(emptyList())
            }
            busyFinalizing = false
            pending = emptyList()
            message = "نسخه‌های فشرده با پسوند _slim کنار اصل‌ها ذخیره شدند."
            afterFinalize()
        }
    }

    /** نسخه‌های فشرده دور ریخته شوند و اصل‌ها بمانند. */
    fun discardCompressed() {
        if (busyFinalizing) return
        busyFinalizing = true
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                prefs.pending().forEach { library.deleteOwned(Uri.parse(it.newUri)) }
                prefs.setPending(emptyList())
            }
            busyFinalizing = false
            pending = emptyList()
            message = "نسخه‌های فشرده حذف شدند؛ اصل‌ها دست‌نخورده‌اند."
            afterFinalize()
        }
    }

    private fun afterFinalize() {
        val s = Hub.summary.value
        if (s == null || s.remaining.isEmpty()) {
            Hub.summary.value = null
        }
        lastScan = 0
        refresh()
    }
}
