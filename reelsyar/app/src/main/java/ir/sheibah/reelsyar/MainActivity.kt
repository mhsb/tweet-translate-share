package ir.sheibah.reelsyar

import android.Manifest
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(applicationContext)
        val settings = Settings(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) { App(settings) }
                    }
                }
            }
            // صفحه هنگام پردازش روشن بماند.
            val working = Jobs.status.isNotEmpty()
            SideEffect {
                if (working) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}

@Composable
private fun App(settings: Settings) {
    var screen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("home") }
    val context = LocalContext.current
    BackHandler(screen != "home") { screen = "home" }

    fun addVideo(uri: Uri) {
        val duration = runCatching {
            MediaMetadataRetriever().let { r ->
                try {
                    r.setDataSource(context, uri)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
                } finally {
                    r.release()
                }
            }
        }.getOrDefault(0L)
        if (duration <= 0) {
            Toast.makeText(context, "ویدیو خوانده نشد", Toast.LENGTH_LONG).show()
            return
        }
        val p = Project(source = uri.toString(), durationMs = duration)
        Repo.add(p)
        if (settings.hasApi && settings["auto"] == "1") Jobs.transcribe(context, settings, p.id)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach {
            runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            addVideo(it)
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.CAMERA] == true) screen = "camera"
        else Toast.makeText(context, "اجازه‌ی دوربین لازم است", Toast.LENGTH_LONG).show()
    }

    when {
        screen == "camera" -> CameraScreen(settings, onRecorded = ::addVideo, onClose = { screen = "home" })
        screen == "settings" -> SettingsScreen(settings) { screen = "home" }
        Repo.get(screen) != null -> EditorScreen(settings, screen) { screen = "home" }
        else -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("ریلزیار", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { screen = "settings" }) { Text("تنظیمات") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                    modifier = Modifier.weight(1f),
                ) { Text("⏺ ضبط ویدیو") }
                OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) {
                    Text("انتخاب از گالری")
                }
            }
            if (!settings.hasApi) Text("برای زیرنویس و کپشن، آدرس و کلید API را در تنظیمات وارد کنید.", color = MaterialTheme.colorScheme.error)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Repo.projects, key = { it.id }) { p ->
                    val date = SimpleDateFormat("MM/dd  HH:mm", Locale.US).format(Date(p.createdAt))
                    val state = Jobs.status[p.id] ?: Jobs.errors[p.id]?.let { "خطا" } ?: when {
                        p.published -> "منتشر شد ✓"
                        p.output.isNotEmpty() -> "آماده‌ی انتشار"
                        p.subs.isNotEmpty() -> "منتظر بازبینی"
                        else -> "خام"
                    }
                    Card(Modifier.fillMaxWidth().clickable { screen = p.id }) {
                        Column(Modifier.padding(12.dp)) {
                            Text("$date  •  ${time(p.durationMs)}")
                            Text(state, color = MaterialTheme.colorScheme.primary)
                            if (p.caption.isNotBlank()) Text(p.caption, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

fun time(ms: Long): String = String.format(Locale.US, "%d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10)
