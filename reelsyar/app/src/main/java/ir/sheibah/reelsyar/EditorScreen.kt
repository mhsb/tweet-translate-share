package ir.sheibah.reelsyar

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private fun publish(context: Context, p: Project) {
    val uri = Uri.parse(p.output)
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("caption", p.caption))
    val send = Intent(Intent.ACTION_SEND)
        .setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("video", uri)
    Toast.makeText(context, "کپشن کپی شد؛ در اینستاگرام بچسبانید", Toast.LENGTH_LONG).show()
    try {
        context.startActivity(Intent(send).setPackage("com.instagram.android"))
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent.createChooser(send, "انتشار"))
    }
}

@Composable
fun EditorScreen(settings: Settings, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val p = Repo.get(id) ?: return
    val busy = Jobs.busy(id)
    var position by remember { mutableLongStateOf(0L) }
    var confirmDelete by remember { mutableStateOf(false) }
    val player = remember(id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(p.source)))
            prepare()
            seekTo(p.trimStartMs)
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(100)
        }
    }
    fun change(f: (Project) -> Project) = Repo.update(id, f)
    // هر تغییر در ظاهر ویدیو، خروجی قبلی را باطل می‌کند.
    fun edit(f: (Project) -> Project) = change { f(it).copy(output = "") }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Box(Modifier.fillMaxWidth().height(300.dp).background(Color.Black)) {
            AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxSize())
            p.subs.firstOrNull { position >= it.startMs && position < it.endMs }?.let {
                Text(
                    it.text, color = Color.White, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp, start = 12.dp, end = 12.dp)
                        .background(Color(0xA6000000)).padding(6.dp),
                )
            }
        }
        (Jobs.status[id])?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(Modifier.weight(1f))
                Text(it, Modifier.padding(8.dp))
                TextButton(onClick = { Jobs.cancel(id) }) { Text("لغو") }
            }
        }
        Jobs.errors[id]?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("برش: ${time(p.trimStartMs)} تا ${time(p.trimEndMs)}")
                RangeSlider(
                    value = p.trimStartMs.toFloat()..p.trimEndMs.toFloat(),
                    valueRange = 0f..p.durationMs.toFloat(),
                    enabled = !busy,
                    onValueChange = { r ->
                        val start = r.start.toLong()
                        val end = r.endInclusive.toLong()
                        if (end - start >= 1000) {
                            player.seekTo(if (start != p.trimStartMs) start else end)
                            edit { it.copy(trimStartMs = start, trimEndMs = end) }
                        }
                    },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(p.burnSubs, { v -> edit { it.copy(burnSubs = v) } }, enabled = !busy)
                    Text("زیرنویس")
                    Spacer(Modifier.width(16.dp))
                    Checkbox(p.useLogo, { v -> edit { it.copy(useLogo = v) } }, enabled = !busy)
                    Text("لوگو")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { Jobs.transcribe(context, settings, id) }, enabled = !busy && settings.hasApi) {
                        Text(if (p.subs.isEmpty()) "ساخت زیرنویس" else "ساخت دوباره")
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val end = (position + 2000).coerceAtMost(p.durationMs)
                            edit { q -> q.copy(subs = (q.subs + Sub(position, end, "متن")).sortedBy { it.startMs }) }
                        },
                    ) { Text("افزودن در ${time(position)}") }
                }
            }
            items(p.subs, key = { it.id }) { sub ->
                fun replace(new: Sub) = edit { q -> q.copy(subs = q.subs.map { if (it.id == sub.id) new else it }) }
                OutlinedTextField(
                    value = sub.text,
                    onValueChange = { replace(sub.copy(text = it)) },
                    enabled = !busy,
                    label = { Text("${time(sub.startMs)} – ${time(sub.endMs)}") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(onClick = { player.seekTo(sub.startMs); player.play() }) { Text("▶ پخش") }
                    TextButton(enabled = !busy, onClick = { if (position < sub.endMs) replace(sub.copy(startMs = position)) }) {
                        Text("شروع=الان")
                    }
                    TextButton(enabled = !busy, onClick = { if (position > sub.startMs) replace(sub.copy(endMs = position)) }) {
                        Text("پایان=الان")
                    }
                    TextButton(enabled = !busy, onClick = { edit { q -> q.copy(subs = q.subs.filter { it.id != sub.id }) } }) {
                        Text("حذف")
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = p.caption,
                    onValueChange = { v -> change { it.copy(caption = v) } },
                    label = { Text("کپشن") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
                TextButton(onClick = { Jobs.captions(settings, id) }, enabled = !busy && settings.hasApi && p.subs.isNotEmpty()) {
                    Text("پیشنهاد کپشن با هوش مصنوعی")
                }
                p.suggestions.forEach { s ->
                    Card(onClick = { change { it.copy(caption = s) } }, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        Text(s, Modifier.padding(10.dp))
                    }
                }
                TextButton(onClick = { confirmDelete = true }, enabled = !busy) {
                    Text("حذف از فهرست", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (p.output.isEmpty()) {
            Button(
                onClick = { player.pause(); Jobs.export(context, settings, id) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("تأیید و ساخت ویدیوی نهایی") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { player.pause(); publish(context, p); change { it.copy(published = true) } },
                    modifier = Modifier.weight(1f),
                ) { Text("انتشار در اینستاگرام") }
                OutlinedButton(onClick = {
                    player.setMediaItem(MediaItem.fromUri(Uri.parse(p.output)))
                    player.prepare()
                    player.play()
                }) { Text("دیدن خروجی") }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("حذف از فهرست؟") },
        text = { Text("فایل‌های ویدیو در گالری باقی می‌مانند.") },
        confirmButton = { TextButton(onClick = { Repo.remove(id); onBack() }) { Text("حذف") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("انصراف") } },
    )
}
