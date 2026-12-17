package ir.inarobeg.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, vm: AppVm, tab: Boolean = false, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (tab) NoInsets else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 1) },
                navigationIcon = {
                    if (!tab) IconButton(onClick = { vm.screen = Screen.Main }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") }
                },
            )
        },
        content = content,
    )
}

// ---------------- history ----------------
@Composable
fun HistoryScreen(vm: AppVm) {
    var open by remember { mutableStateOf<Long?>(null) }
    Page("تاریخچه‌ی خرید", vm, tab = true) { pad ->
        if (vm.trips.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("هنوز خریدی ثبت نشده.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(vm.trips, key = { it.id }) { t ->
                    Card(
                        Modifier.fillMaxWidth().clickable {
                            open = if (open == t.id) null else t.id
                            vm.loadTripItems(t.id)
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row {
                                Text(fmtDate(t.endedAt), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                Text(money(t.total), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "${faDigits(t.bought.toString())} کالا خریداری شد" +
                                    if (t.skipped > 0) "، ${faDigits(t.skipped.toString())} کالا نخریده" else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            AnimatedVisibility(visible = open == t.id) {
                                Column(Modifier.padding(top = 8.dp)) {
                                    HorizontalDivider()
                                    val rows = vm.tripItems[t.id]
                                    if (rows == null) {
                                        Text("در حال بارگذاری…", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        rows.forEach { r ->
                                            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                                Text(
                                                    (if (r.bought) "" else "✗ ") + r.name + " × " + fmtNum(r.qty),
                                                    Modifier.weight(1f),
                                                    color = if (r.bought) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                                )
                                                if (r.bought && r.price > 0) Text(money(r.price * r.qty), style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedButton(onClick = { vm.buyAgain(t.id) }) { Text("دوباره به لیست اضافه کن") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- chat ----------------
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(vm: AppVm) {
    var text by remember { mutableStateOf("") }
    val state = rememberLazyListState()
    var del by remember { mutableStateOf<Msg?>(null) }
    LaunchedEffect(vm.msgs.size) {
        if (vm.msgs.isNotEmpty()) state.animateScrollToItem(vm.msgs.size - 1)
    }
    fun send() {
        if (text.isNotBlank()) {
            vm.sendMsg(text)
            text = ""
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = NoInsets,
        topBar = { ChatBar(vm) },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f),
                        placeholder = { Text("پیام…") }, shape = RoundedCornerShape(20.dp), maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                    )
                    Spacer(Modifier.size(8.dp))
                    FilledIconButton(onClick = { send() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Send, "ارسال")
                    }
                }
            }
        },
    ) { pad ->
        if (vm.msgs.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("هنوز پیامی نیست.\nهرچه در لیست نمی‌گنجد اینجا بنویسید؛ مثلاً برند مورد نظر.", Modifier.padding(32.dp))
            }
        } else {
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(), state = state,
                contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(vm.msgs, key = { it.id }) { m ->
                    val mine = m.userId == vm.user?.id
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
                        Column(
                            Modifier.widthIn(max = 290.dp)
                                .background(
                                    if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(16.dp),
                                )
                                .combinedClickable(onClick = {}, onLongClick = { if (mine) del = m })
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            if (!mine) Text(vm.memberName(m.userId), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(m.body)
                            Text(fmtTime(m.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                        }
                    }
                }
            }
        }
    }
    del?.let { m ->
        ConfirmDialog("حذف پیام", "این پیام برای همه پاک شود؟", "حذف", { vm.deleteMsg(m.id); del = null }, { del = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatBar(vm: AppVm) {
    TopAppBar(
        title = { Text("گفتگوی ${vm.active?.name ?: ""}", fontWeight = FontWeight.Bold, maxLines = 1) },
    )
}

// ---------------- members ----------------
@Composable
fun MembersScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val l = vm.active
    val isOwner = l != null && l.ownerId == vm.user?.id
    var link by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    var leave by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Member?>(null) }

    Page("اعضای لیست", vm) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(l?.name ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            vm.members.forEach { m ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name + if (m.id == vm.user?.id) " (شما)" else "", fontWeight = FontWeight.Bold)
                            Text(m.email, style = MaterialTheme.typography.bodySmall, modifier = Modifier)
                        }
                        Text(if (m.role == "owner") "سازنده" else "عضو", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (isOwner && m.id != vm.user?.id) {
                            TextButton(onClick = { removing = m }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            if (isOwner) {
                Button(
                    onClick = { scope.launch { link = vm.inviteLink() } },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Text("ساخت لینک دعوت (۷ روز اعتبار)") }
            }
            link?.let { lk ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(lk, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val i = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "به لیست خرید «${l?.name}» در ایناروبگیر بپیوندید:\n$lk")
                                }
                                ctx.startActivity(Intent.createChooser(i, "ارسال دعوت‌نامه"))
                            }) { Text("اشتراک‌گذاری") }
                            OutlinedButton(onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("link", lk))
                            }) { Text("کپی") }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            if (isOwner) {
                OutlinedButton(onClick = { rename = true }, modifier = Modifier.fillMaxWidth()) { Text("تغییر نام لیست") }
                TextButton(onClick = { delete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("حذف لیست", color = MaterialTheme.colorScheme.error)
                }
            } else if (l != null) {
                TextButton(onClick = { leave = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("ترک لیست", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    removing?.let { m ->
        ConfirmDialog("حذف عضو", "«${m.name}» از این لیست خارج شود؟", "حذف", { removing = null; vm.removeMember(m) }, { removing = null })
    }
    if (rename) PromptDialog("تغییر نام لیست", "نام جدید", "ذخیره", initial = l?.name ?: "", onConfirm = { rename = false; vm.renameList(it) }, onDismiss = { rename = false })
    if (leave) ConfirmDialog("ترک لیست", "از این لیست خارج می‌شوید.", "ترک", { leave = false; vm.leaveList() }, { leave = false })
    if (delete) ConfirmDialog("حذف لیست", "لیست با همه‌ی کالاها و تاریخچه‌اش برای همه‌ی اعضا پاک می‌شود. مطمئنید؟", "حذف", { delete = false; vm.deleteList() }, { delete = false })
}

// ---------------- account ----------------
@Composable
fun AccountScreen(vm: AppVm) {
    val u = vm.user
    var name by remember { mutableStateOf(u?.name ?: "") }
    var pass by remember { mutableStateOf("") }
    var out by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    var fb by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setNotify(true) else vm.toast("بدون اجازه‌ی اعلان، خبری نمی‌رسد.")
    }
    Page("حساب من", vm) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(u?.email ?: "", style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
            OutlinedTextField(name, { name = it }, label = { Text("نام نمایشی") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.updateName(name) }, enabled = name.isNotBlank() && name.trim() != u?.name) { Text("ذخیره‌ی نام") }
            HorizontalDivider()
            OutlinedTextField(
                pass, { pass = it }, label = { Text("رمز عبور جدید") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Button(onClick = { vm.changePassword(pass); pass = "" }, enabled = pass.length >= 6) { Text("تغییر رمز") }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("اعلان پیام و کالای جدید", fontWeight = FontWeight.Bold)
                    Text(
                        "هر ۱۵ تا ۳۰ دقیقه یک‌بار بررسی می‌شود (بدون نیاز به سرویس گوگل). فوری نیست.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = vm.notifyOn,
                    onCheckedChange = { on ->
                        if (!on) vm.setNotify(false)
                        else if (Build.VERSION.SDK_INT >= 33 && !Notify.canPost(ctx)) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else vm.setNotify(true)
                    },
                )
            }
            HorizontalDivider()
            if (vm.isAdmin) {
                OutlinedButton(onClick = { vm.screen = Screen.Admin }, modifier = Modifier.fillMaxWidth()) { Text("مدیریت کاربران") }
            }
            OutlinedButton(onClick = { fb = true }, modifier = Modifier.fillMaxWidth()) { Text("ارسال نظر یا گزارش مشکل") }
            OutlinedButton(onClick = { out = true }, modifier = Modifier.fillMaxWidth()) { Text("خروج از حساب") }
            TextButton(onClick = { del = true }, modifier = Modifier.fillMaxWidth()) {
                Text("حذف حساب", color = MaterialTheme.colorScheme.error)
            }
            Text("نسخه‌ی ${faDigits(BuildConfig.VERSION_NAME)}", style = MaterialTheme.typography.labelSmall)
        }
    }
    if (out) ConfirmDialog("خروج", "از حساب خارج شوید؟", "خروج", { out = false; vm.signOut() }, { out = false })
    if (del) ConfirmDialog(
        "حذف حساب", "حساب شما و لیست‌هایی که فقط خودتان عضوشان هستید برای همیشه پاک می‌شود. برگشت ندارد.", "حذف حساب",
        { del = false; vm.deleteAccount() }, { del = false },
    )
    if (fb) PromptDialog("نظر شما", "پیام", "ارسال", onConfirm = { fb = false; vm.sendFeedback("idea", it) }, onDismiss = { fb = false })
}
