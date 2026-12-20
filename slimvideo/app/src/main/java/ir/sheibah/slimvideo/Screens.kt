package ir.sheibah.slimvideo

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// ============================== ریشه ==============================

@Composable
fun Root(vm: MainViewModel) {
    val run by Hub.run.collectAsStateWithLifecycle()
    val summary by Hub.summary.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    val r = run
    val running = r is RunState.Running
    LaunchedEffect(running) { if (!running) vm.onRunFinished() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.systemBarsPadding()) {
            when {
                !vm.hasPermission -> PermissionScreen(vm)
                r is RunState.Running -> RunningScreen(vm, r)
                vm.pending.isNotEmpty() || summary != null -> ResultScreen(vm, summary)
                else -> HomeScreen(vm) { showSettings = true }
            }
        }
    }
    if (showSettings) SettingsDialog(vm) { showSettings = false }
}

// ============================== مجوز ==============================

@Composable
fun PermissionScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.onPermissionResult() }

    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(88.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("▶", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("ویدیو سبک", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            "ویدیوهای پوشه‌ی دوربین را بررسی می‌کنم و نشان می‌دهم با فشرده‌سازی هوشمند چقدر فضا آزاد می‌شود. " +
                "هیچ فایلی بدون تأیید تو حذف نمی‌شود و همه‌چیز روی خود گوشی انجام می‌شود.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = {
                val perms = buildList {
                    if (Build.VERSION.SDK_INT >= 33) {
                        add(Manifest.permission.READ_MEDIA_VIDEO)
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        add(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }
                launcher.launch(perms.toTypedArray())
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("اجازه‌ی دسترسی به ویدیوها") }
        TextButton(onClick = {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            )
        }) { Text("اگر پنجره‌ی اجازه باز نشد: تنظیمات برنامه") }
    }
}

// ============================== خانه ==============================

@Composable
fun HomeScreen(vm: MainViewModel, onSettings: () -> Unit) {
    val selectedPlans = remember(vm.plans, vm.selected) {
        vm.plans.filter { it.item.id in vm.selected }
    }
    val saving = selectedPlans.sumOf { it.savedBytes }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "ویدیو سبک",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "تنظیمات")
            }
        }

        when {
            vm.scanning -> ScanningView(vm)
            vm.plans.isEmpty() -> EmptyView(vm)
            else -> {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    vm.message?.let { m ->
                        item(key = "msg") { MessageCard(m) { vm.message = null } }
                    }
                    item(key = "hero") {
                        HeroCard(saving, selectedPlans.size, vm.plans.size, vm.totalSaved)
                    }
                    item(key = "profile") { ProfilePicker(vm) }
                    item(key = "listhead") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "ویدیوهای دوربین",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            val all = vm.selected.size == vm.plans.size
                            TextButton(onClick = { vm.selectAll(!all) }) {
                                Text(if (all) "برداشتن همه" else "انتخاب همه")
                            }
                        }
                    }
                    items(vm.plans, key = { it.item.id }) { p ->
                        PlanRow(p, p.item.id in vm.selected) { vm.toggle(p.item.id) }
                    }
                    if (vm.optimalCount > 0) {
                        item(key = "opt") {
                            Text(
                                "${faInt(vm.optimalCount)} ویدیوی بزرگ دیگر از قبل بهینه است و نیازی به فشرده‌سازی ندارد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                BottomBar(selectedPlans.size, saving) { vm.startCompression() }
            }
        }
    }
}

@Composable
private fun HeroCard(saving: Long, selected: Int, total: Int, alreadySaved: Long) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "فضایی که می‌توانی آزاد کنی",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "≈ ${faSize(saving)}",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "از ${faInt(selected)} ویدیوی انتخاب‌شده (از ${faInt(total)} ویدیوی قابل‌فشرده‌سازی)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (alreadySaved > 0) {
                Text(
                    "تا امروز ${faSize(alreadySaved)} آزاد کرده‌ای",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePicker(vm: MainViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Profile.entries.forEach { p ->
                FilterChip(
                    selected = vm.profile == p,
                    onClick = { vm.chooseProfile(p) },
                    label = {
                        Text(
                            p.title,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            vm.profile.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanRow(p: Plan, checked: Boolean, onToggle: () -> Unit) {
    Card(
        onClick = onToggle,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 8.dp))
            Thumb(p.item.uri, Modifier.size(64.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    Jalali.format(p.item.dateTaken),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${resolutionLabel(p.item.shortSide)} · ${faDuration(p.item.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${faSize(p.item.size)} ← ${faSize(p.estOutBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            "${faInt(p.savedPercent)}٪ کمتر",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Thumb(uri: Uri, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val key = uri.toString()
    var bmp by remember(key) { mutableStateOf(ThumbCache.get(key)) }
    LaunchedEffect(key) {
        if (bmp == null) {
            val b = withContext(Dispatchers.IO) {
                ThumbCache.gate.withPermit {
                    runCatching {
                        ctx.contentResolver.loadThumbnail(uri, Size(192, 192), null).asImageBitmap()
                    }.getOrNull()
                }
            }
            if (b != null) {
                ThumbCache.put(key, b)
                bmp = b
            }
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun BottomBar(count: Int, saving: Long, onStart: () -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = onStart,
                enabled = count > 0,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    if (count > 0) "فشرده‌سازی ${faInt(count)} ویدیو" else "ویدیویی انتخاب نشده",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                if (count > 0) "حدود ${faSize(saving)} آزاد می‌شود · بهتر است گوشی به شارژر وصل باشد" else " ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MessageCard(text: String, onClose: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            TextButton(onClick = onClose) { Text("باشه") }
        }
    }
}

@Composable
private fun ScanningView(vm: MainViewModel) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (vm.scanTotal > 0) {
            LinearProgressIndicator(
                progress = { vm.scanDone.toFloat() / vm.scanTotal },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("در حال بررسی ویدیوهای دوربین…", style = MaterialTheme.typography.titleMedium)
        if (vm.scanTotal > 0) {
            Text(
                "${faInt(vm.scanDone)} از ${faInt(vm.scanTotal)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyView(vm: MainViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        vm.message?.let { m -> MessageCard(m) { vm.message = null } }
        Text("همه‌چیز سبک است", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "ویدیوی بزرگی در پوشه‌ی دوربین پیدا نشد که فشرده‌سازی‌اش به‌صرفه باشد." +
                if (vm.totalSaved > 0) "\nتا امروز ${faSize(vm.totalSaved)} آزاد کرده‌ای." else "",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProfilePicker(vm)
        OutlinedButton(onClick = { vm.refresh() }) { Text("بررسی دوباره") }
    }
}

// ============================== در حال اجرا ==============================

@Composable
fun RunningScreen(vm: MainViewModel, r: RunState.Running) {
    val overall = ((r.index + r.fileProgress) / r.total).coerceIn(0f, 1f)
    val elapsedSec = (SystemClock.elapsedRealtime() - r.startedAt) / 1000
    val etaSec = if (overall > 0.04f) ((elapsedSec / overall) * (1 - overall)).toLong() else -1L

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("در حال فشرده‌سازی", style = MaterialTheme.typography.titleLarge)
        Text(
            faInt((overall * 100).toInt()) + "٪",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        LinearProgressIndicator(
            progress = { overall },
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
        )
        Text("ویدیو ${faInt(r.index + 1)} از ${faInt(r.total)}", style = MaterialTheme.typography.titleMedium)
        Text(
            r.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (etaSec >= 0) {
            Text("زمان باقی‌مانده: ${faEta(etaSec)}", style = MaterialTheme.typography.bodyMedium)
        }
        if (r.savedSoFar > 0) {
            Text(
                "تا اینجا حدود ${faSize(r.savedSoFar)} صرفه‌جویی شده",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        r.note?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        Text(
            "می‌توانی برنامه را ببندی؛ کار در پس‌زمینه ادامه دارد. گوشی را شارژ نگه دار و خاموش نکن.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { vm.cancelRun() }) { Text("لغو") }
    }
}

// ============================== نتیجه و جایگزینی ==============================

@Composable
fun ResultScreen(vm: MainViewModel, summary: Summary?) {
    val swaps = vm.pending
    val origTotal = swaps.sumOf { it.origSize }
    val newTotal = swaps.sumOf { it.newSize }
    val busy = vm.busyFinalizing
    val remaining = summary?.remaining.orEmpty()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (swaps.isNotEmpty()) {
            Text("آماده‌ی آزادسازی فضا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${faInt(swaps.size)} ویدیو فشرده شد",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        faSize((origTotal - newTotal).coerceAtLeast(0)),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "فضا آزاد می‌شود؛ از ${faSize(origTotal)} به ${faSize(newTotal)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                "فایل‌های اصلی هنوز سر جایشان‌اند. با تأیید تو (یک پنجره‌ی تأیید از خود اندروید) حذف می‌شوند " +
                    "و نسخه‌ی فشرده با همان نام و تاریخ ضبط جایگزین می‌شود.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { vm.replaceOriginals() },
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("جایگزین کن و فضا را آزاد کن", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { vm.keepBoth() },
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("هر دو را نگه دار") }
            TextButton(onClick = { vm.discardCompressed() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("نسخه‌های فشرده را دور بینداز")
            }
        } else {
            Text("نتیجه", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        summary?.let { SummaryBlock(it) }
        vm.message?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }

        if (swaps.isEmpty()) {
            if (remaining.isNotEmpty()) {
                Button(
                    onClick = { vm.continueRemaining() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("ادامه‌ی ${faInt(remaining.size)} ویدیوی باقی‌مانده") }
            }
            OutlinedButton(onClick = { vm.dismissSummary() }, modifier = Modifier.fillMaxWidth()) {
                Text("بازگشت")
            }
        }
    }
}

@Composable
private fun SummaryBlock(s: Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (s.done > 0) SummaryLine("• ${faInt(s.done)} ویدیو با موفقیت فشرده شد.")
        if (s.noGain > 0) SummaryLine("• ${faInt(s.noGain)} ویدیو فایده‌ی چندانی نداشت و دست نخورد.")
        if (s.failed > 0) SummaryLine("• ${faInt(s.failed)} ویدیو فشرده نشد (فرمت یا انکودر گوشی پشتیبانی نکرد).")
        s.message?.let { SummaryLine(it) }
        if (s.done == 0 && s.failed == 0 && s.noGain == 0 && s.message == null) {
            SummaryLine("ویدیویی پردازش نشد.")
        }
    }
}

@Composable
private fun SummaryLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ============================== تنظیمات ==============================

@Composable
fun SettingsDialog(vm: MainViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("بستن") } },
        title = { Text("تنظیمات") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SettingSwitch(
                    title = "اسکن کل پوشه‌ی DCIM",
                    desc = "اگر دوربین گوشی ویدیوها را در پوشه‌ای غیر از Camera ذخیره می‌کند روشن کن.",
                    checked = vm.scanAll,
                    enabled = true,
                    onChange = { vm.changeScanAll(it) },
                )
                SettingSwitch(
                    title = "استفاده از HEVC",
                    desc = if (Encoders.hasHevc) {
                        "فایل‌های کوچک‌تر (حدود ۳۸٪ کمتر)، اما روی گوشی‌های قدیمی کندتر است و همه‌ی پخش‌کننده‌ها آن را نمی‌شناسند."
                    } else {
                        "این گوشی انکودر سخت‌افزاری HEVC ندارد."
                    },
                    checked = vm.useHevc,
                    enabled = Encoders.hasHevc,
                    onChange = { vm.setHevc(it) },
                )
                Text(
                    "مجموع فضای آزادشده: ${faSize(vm.totalSaved)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "ساخته‌شده توسط حسین شیبه · sheibah.ir\nنسخه ۰٫۱",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun SettingSwitch(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
