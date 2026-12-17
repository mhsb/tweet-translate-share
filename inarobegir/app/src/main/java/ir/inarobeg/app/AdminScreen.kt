package ir.inarobeg.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private fun adminDay(s: String?): String {
    if (s.isNullOrBlank()) return "—"
    val t = s.trim().replace(' ', 'T')
    val z = if (t.endsWith("Z") || Regex("[+-]\\d\\d:?\\d\\d$").containsMatchIn(t)) t else t + "Z"
    return fmtDay(z)
}

@Composable
fun AdminScreen(vm: AppVm) {
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<AdminUser?>(null) }
    var pwFor by remember { mutableStateOf<AdminUser?>(null) }
    var confirm by remember { mutableStateOf<Pair<AdminUser, String>?>(null) }
    var link by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    LaunchedEffect(q) {
        delay(300)
        vm.loadAdminUsers(q.trim())
    }

    Page("مدیریت کاربران", vm) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(
                q, { q = it }, singleLine = true, placeholder = { Text("جستجوی نام یا ایمیل") },
                modifier = Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(16.dp),
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.adminUsers, key = { it.id }) { u ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        elevation = CardDefaults.cardElevation(2.dp), shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(u.name.ifBlank { "—" }, fontWeight = FontWeight.Bold)
                                if (u.admin) Text("ادمین", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                                if (u.blocked) Text("مسدود", color = Color(0xFFD64545), style = MaterialTheme.typography.labelMedium)
                            }
                            Text(u.email, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
                            Text(
                                "عضویت: ${adminDay(u.createdAt)} · آخرین فعالیت: ${adminDay(u.lastActive)} · لیست: ${faDigits(u.owned.toString())} / ${faDigits(u.member.toString())}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { sel = u }) { Text("اقدام…") }
                            }
                        }
                    }
                }
                item {
                    if (vm.adminUsers.size < vm.adminTotal) {
                        TextButton(onClick = { vm.loadAdminUsers(q.trim(), more = true) }, modifier = Modifier.fillMaxWidth()) { Text("نمایش بیشتر") }
                    }
                    Text(
                        "${faDigits(vm.adminUsers.size.toString())} از ${faDigits(vm.adminTotal.toString())} کاربر",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }

    sel?.let { u ->
        val opts = listOf(
            (if (u.blocked) "رفع مسدودی" else "مسدود کردن") to (if (u.blocked) "unblock" else "block"),
            "ساخت لینک بازیابی رمز (۲۴ ساعته)" to "reset_link",
            "تعیین رمز موقت" to "set_password",
            (if (u.admin) "حذف از ادمین‌ها" else "ادمین کردن") to (if (u.admin) "remove_admin" else "make_admin"),
            "حذف حساب" to "delete",
        )
        AlertDialog(
            onDismissRequest = { sel = null },
            title = { Text(u.email, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr)) },
            text = {
                Column {
                    opts.forEach { (label, act) ->
                        TextButton(
                            onClick = {
                                sel = null
                                when (act) {
                                    "set_password" -> pwFor = u
                                    "block", "delete" -> confirm = u to act
                                    "reset_link" -> vm.adminAct(u, act, onLink = { link = it })
                                    else -> vm.adminAct(u, act)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(label, color = if (act == "delete") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sel = null }) { Text("بستن") } },
        )
    }
    pwFor?.let { u ->
        PromptDialog(
            "رمز موقت", "رمز (دست‌کم ۸ نویسه)", "ثبت",
            hint = "کاربر از همه‌ی دستگاه‌ها خارج می‌شود. رمز را به خودش بدهید.",
            onConfirm = { pwFor = null; vm.adminAct(u, "set_password", password = it) },
            onDismiss = { pwFor = null },
        )
    }
    confirm?.let { (u, act) ->
        ConfirmDialog(
            if (act == "delete") "حذف حساب" else "مسدود کردن",
            if (act == "delete") "حساب «${u.email}» و داده‌هایش برای همیشه پاک می‌شود." else "«${u.email}» مسدود و از همه‌ی دستگاه‌ها خارج می‌شود.",
            if (act == "delete") "حذف" else "مسدود",
            { confirm = null; vm.adminAct(u, act) }, { confirm = null },
        )
    }
    link?.let { l ->
        AlertDialog(
            onDismissRequest = { link = null },
            title = { Text("لینک بازیابی") },
            text = { Text(l, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)) },
            confirmButton = {
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("link", l))
                    vm.toast("کپی شد.")
                    link = null
                }) { Text("کپی") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, l)
                    ctx.startActivity(Intent.createChooser(i, "ارسال لینک").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    link = null
                }) { Text("ارسال") }
            },
        )
    }
}
