package ir.sheibah.slimvideo

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

// ============================== اجزای مشترک ==============================

@Composable
private fun Badge(text: String, fg: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = bg) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ResBadge(shortSide: Int) {
    val sem = LocalSem.current
    val cs = MaterialTheme.colorScheme
    val (fg, bg) = when {
        shortSide >= 1440 -> sem.purpleFg to sem.purpleBg
        shortSide >= 1080 -> sem.blueFg to sem.blueBg
        shortSide >= 720 -> cs.primary to cs.primaryContainer
        else -> cs.onSurfaceVariant to cs.surfaceVariant
    }
    Badge(resolutionLabel(shortSide), fg, bg)
}

@Composable
private fun SavingBadge(percent: Int) {
    val sem = LocalSem.current
    if (percent >= 50) {
        Badge("${faInt(percent)}٪ کمتر", sem.goodFg, sem.goodBg)
    } else {
        Badge("${faInt(percent)}٪ کمتر", sem.warnFg, sem.warnBg)
    }
}

@Composable
private fun HeroBox(content: @Composable () -> Unit) {
    val sem = LocalSem.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(sem.heroA, sem.heroB)))
            .padding(20.dp)
    ) { content() }
}

@Composable
private fun Thumb(uri: Uri, modifier: Modifier = Modifier, onPlay: (() -> Unit)? = null) {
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
    val base = modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
    Box(if (onPlay != null) base.clickable(onClick = onPlay) else base) {
        bmp?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (onPlay != null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) { Text("▶", color = Color.White, fontSize = 12.sp) }
        }
    }
}

// ============================== پیش‌نمایش ویدیو ==============================

class PreviewTab(val label: String, val uri: Uri, val good: Boolean)

class PreviewReq(val title: String, val tabs: List<PreviewTab>, val info: String)

@Composable
private fun VideoPlayer(uri: Uri, modifier: Modifier = Modifier) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(uri) {
        onDispose { view?.stopPlayback() }
    }
    AndroidView(
        modifier = modifier,
        factory = { c ->
            val frame = FrameLayout(c)
            val vv = VideoView(c)
            vv.setMediaController(MediaController(c))
            vv.setOnPreparedListener { vv.start() }
            vv.setOnErrorListener { _, _, _ -> true }
            vv.setVideoURI(uri)
            frame.addView(
                vv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
            view = vv
            frame
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewDialog(req: PreviewReq, onClose: () -> Unit) {
    val sem = LocalSem.current
    var tab by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Column(Modifier.padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        req.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onClose) { Text("✕  بستن") }
                }
                if (req.tabs.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        req.tabs.forEachIndexed { i, t ->
                            val fg = if (t.good) sem.goodFg else sem.badFg
                            val bg = if (t.good) sem.goodBg else sem.badBg
                            FilterChip(
                                selected = tab == i,
                                onClick = { tab = i },
                                label = {
                                    Text(t.label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = bg,
                                    selectedLabelColor = fg,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .background(Color.Black),
                ) {
                    key(req.tabs[tab].uri) {
                        VideoPlayer(req.tabs[tab].uri, Modifier.fillMaxSize())
                    }
                }
                Text(
                    req.info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
                )
            }
        }
    }
}

// ============================== مجوز ==============================

@Composable
fun PermissionScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val sem = LocalSem.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.onPermissionResult() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(sem.heroA, sem.heroB))),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        }
        Spacer(Modifier.height(24.dp))
        Text(AppInfo.NAME, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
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
        Text(
            AppInfo.SITE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

// ============================== خانه ==============================

@Composable
fun HomeScreen(vm: MainViewModel, onSettings: () -> Unit) {
    val selectedPlans = remember(vm.plans, vm.selected) {
        vm.plans.filter { it.item.id in vm.selected }
    }
    val saving = selectedPlans.sumOf { it.savedBytes }
    var preview by remember { mutableStateOf<PreviewReq?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                AppInfo.NAME,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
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
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            SortBar(vm)
                        }
                    }
                    items(vm.plans, key = { it.item.id }) { p ->
                        PlanRow(
                            p,
                            p.item.id in vm.selected,
                            onToggle = { vm.toggle(p.item.id) },
                            onPlay = {
                                preview = PreviewReq(
                                    title = Jalali.format(p.item.dateTaken),
                                    tabs = listOf(PreviewTab("ویدیوی اصلی", p.item.uri, false)),
                                    info = "${resolutionLabel(p.item.shortSide)} · ${faDuration(p.item.durationMs)} · ${faSize(p.item.size)}",
                                )
                            },
                        )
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
    preview?.let { PreviewDialog(it) { preview = null } }
}

@Composable
private fun HeroCard(saving: Long, selected: Int, total: Int, alreadySaved: Long) {
    HeroBox {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("فضایی که می‌توانی آزاد کنی", style = MaterialTheme.typography.bodyMedium, color = Color(0xE6FFFFFF))
            Text(
                "≈ ${faSize(saving)}",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                "از ${faInt(selected)} ویدیوی انتخاب‌شده (از ${faInt(total)} ویدیوی قابل‌فشرده‌سازی)",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xE6FFFFFF),
            )
            if (alreadySaved > 0) {
                Text(
                    "تا امروز ${faSize(alreadySaved)} آزاد کرده‌ای",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFE9A8),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfilePicker(vm: MainViewModel) {
    val sem = LocalSem.current
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Profile.entries.forEach { p ->
                val (fg, bg) = when (p) {
                    Profile.QUALITY -> sem.blueFg to sem.blueBg
                    Profile.BALANCED -> cs.primary to cs.primaryContainer
                    Profile.SAVER -> sem.warnFg to sem.warnBg
                }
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
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = bg,
                        selectedLabelColor = fg,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = vm.profile == p,
                        selectedBorderColor = fg,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            vm.profile.hint,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortBar(vm: MainViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("مرتب‌سازی:", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            SortKey.entries.forEach { k ->
                val on = vm.sortKey == k
                val arrow = if (!on) "" else if (vm.sortAsc) "  ↑" else "  ↓"
                FilterChip(
                    selected = on,
                    onClick = { vm.setSort(k) },
                    label = { Text((if (k == SortKey.SIZE) "حجم" else "تاریخ") + arrow) },
                )
            }
        }
        Text(
            when (vm.sortKey) {
                SortKey.SIZE -> if (vm.sortAsc) "کوچک‌ترین‌ها اول" else "بزرگ‌ترین‌ها اول"
                SortKey.DATE -> if (vm.sortAsc) "قدیمی‌ترین‌ها اول" else "جدیدترین‌ها اول"
            } + " · برای برعکس کردن دوباره بزن",
            style = MaterialTheme.typography.labelSmall,
            color = cs.outline,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanRow(p: Plan, checked: Boolean, onToggle: () -> Unit, onPlay: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sem = LocalSem.current
    val container = if (checked) cs.primaryContainer.copy(alpha = 0.35f).compositeOver(cs.surface) else cs.surface
    Card(
        onClick = onToggle,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        border = BorderStroke(if (checked) 1.5.dp else 1.dp, if (checked) cs.primary else cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 8.dp))
            Thumb(p.item.uri, Modifier.size(72.dp), onPlay = onPlay)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Jalali.format(p.item.dateTaken),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ResBadge(p.item.shortSide)
                    Text(
                        faDuration(p.item.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    SavingBadge(p.savedPercent)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        faSize(p.item.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.badFg,
                        fontWeight = FontWeight.Medium,
                    )
                    Text("←", style = MaterialTheme.typography.bodySmall, color = cs.outline)
                    Text(
                        faSize(p.estOutBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.goodFg,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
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
    val sem = LocalSem.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = sem.goodBg),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = sem.goodFg,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            TextButton(onClick = onClose) { Text("باشه", color = sem.goodFg) }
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
    val sem = LocalSem.current
    val overall = ((r.index + r.fileProgress) / r.total).coerceIn(0f, 1f)
    val elapsedSec = (SystemClock.elapsedRealtime() - r.startedAt) / 1000
    val etaSec = if (overall > 0.04f) ((elapsedSec / overall) * (1 - overall)).toLong() else -1L

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("در حال فشرده‌سازی", style = MaterialTheme.typography.titleLarge)
        Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { overall },
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 14.dp,
                color = sem.goodFg,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round,
            )
            Text(
                faInt((overall * 100).toInt()) + "٪",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = sem.goodFg,
            )
        }
        Text("ویدیو ${faInt(r.index + 1)} از ${faInt(r.total)}", style = MaterialTheme.typography.titleMedium)
        Text(
            r.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (etaSec >= 0) {
            Badge("زمان باقی‌مانده: ${faEta(etaSec)}", sem.blueFg, sem.blueBg)
        }
        if (r.savedSoFar > 0) {
            Badge("تا اینجا حدود ${faSize(r.savedSoFar)} صرفه‌جویی شده", sem.goodFg, sem.goodBg)
        }
        r.note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = sem.warnFg,
                textAlign = TextAlign.Center,
            )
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
    val sem = LocalSem.current
    val swaps = vm.pending
    val origTotal = swaps.sumOf { it.origSize }
    val newTotal = swaps.sumOf { it.newSize }
    val busy = vm.busyFinalizing
    val remaining = summary?.remaining.orEmpty()
    var preview by remember { mutableStateOf<PreviewReq?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (swaps.isNotEmpty()) {
            Text("آماده‌ی آزادسازی فضا", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            HeroBox {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${faInt(swaps.size)} ویدیو فشرده شد", color = Color(0xE6FFFFFF))
                    Text(
                        faSize((origTotal - newTotal).coerceAtLeast(0)),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        "فضا آزاد می‌شود؛ از ${faSize(origTotal)} به ${faSize(newTotal)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xE6FFFFFF),
                    )
                }
            }
            Text(
                "پیش از جایگزینی، هر ویدیو را با زدن روی تصویرش ببین و نسخه‌ی اصل و فشرده را مقایسه کن.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            swaps.forEach { s ->
                SwapRow(s) {
                    preview = PreviewReq(
                        title = Jalali.format(s.dateTaken),
                        tabs = listOf(
                            PreviewTab("اصل · ${faSize(s.origSize)}", Uri.parse(s.origUri), false),
                            PreviewTab("فشرده · ${faSize(s.newSize)}", Uri.parse(s.newUri), true),
                        ),
                        info = "برای مقایسه‌ی کیفیت بین دو تب جابه‌جا شو.",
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
                colors = ButtonDefaults.buttonColors(containerColor = sem.goodFg, contentColor = sem.goodBg),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("جایگزین کن و فضا را آزاد کن", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { vm.keepBoth() },
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = sem.blueBg, contentColor = sem.blueFg),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("هر دو را نگه دار") }
            TextButton(onClick = { vm.discardCompressed() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("نسخه‌های فشرده را دور بینداز", color = MaterialTheme.colorScheme.error)
            }
        } else {
            Text("نتیجه", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        summary?.let { SummaryBlock(it) }
        vm.message?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = sem.goodFg)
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
    preview?.let { PreviewDialog(it) { preview = null } }
}

@Composable
private fun SwapRow(s: Swap, onPlay: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sem = LocalSem.current
    val pct = if (s.origSize > 0) ((s.origSize - s.newSize) * 100 / s.origSize).toInt().coerceAtLeast(0) else 0
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(Uri.parse(s.origUri), Modifier.size(72.dp), onPlay = onPlay)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Jalali.format(s.dateTaken),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(faSize(s.origSize), style = MaterialTheme.typography.bodySmall, color = sem.badFg, fontWeight = FontWeight.Medium)
                    Text("←", style = MaterialTheme.typography.bodySmall, color = cs.outline)
                    Text(faSize(s.newSize), style = MaterialTheme.typography.bodySmall, color = sem.goodFg, fontWeight = FontWeight.Bold)
                }
                SavingBadge(pct)
            }
        }
    }
}

@Composable
private fun SummaryBlock(s: Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (s.done > 0) SummaryLine("• ${faInt(s.done)} ویدیو با موفقیت فشرده شد.", LocalSem.current.goodFg)
        if (s.noGain > 0) SummaryLine("• ${faInt(s.noGain)} ویدیو فایده‌ی چندانی نداشت و دست نخورد.", LocalSem.current.warnFg)
        if (s.failed > 0) SummaryLine("• ${faInt(s.failed)} ویدیو فشرده نشد (فرمت یا انکودر گوشی پشتیبانی نکرد).", LocalSem.current.badFg)
        s.message?.let { SummaryLine(it, MaterialTheme.colorScheme.onSurfaceVariant) }
        if (s.done == 0 && s.failed == 0 && s.noGain == 0 && s.message == null) {
            SummaryLine("ویدیویی پردازش نشد.", MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SummaryLine(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

// ============================== تنظیمات ==============================

@Composable
fun SettingsDialog(vm: MainViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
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
                    color = LocalSem.current.goodFg,
                    fontWeight = FontWeight.Medium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(AppInfo.NAME, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    Text(
                        AppInfo.SITE,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://${AppInfo.SITE}"))
                                )
                            }
                        },
                    )
                    Text(
                        "ساخته‌شده توسط حسین شیبه · sheibah.ir",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
