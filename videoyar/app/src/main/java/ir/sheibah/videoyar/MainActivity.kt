package ir.sheibah.videoyar

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var canOpenEitaa by mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onResume() {
        super.onResume()
        canOpenEitaa = Settings.canDrawOverlays(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            VideoYarTheme {
                val scope = rememberCoroutineScope()
                var link by remember { mutableStateOf("") }
                var version by remember { mutableStateOf("…") }
                var updating by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    version = withContext(Dispatchers.IO) { Engine.version(applicationContext) }
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .background(Page)
                        .statusBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Soft(Modifier.size(52.dp), RoundedCornerShape(16.dp), Accent) {
                            Icon(Icons.Download, null, Modifier.size(28.dp))
                        }
                        Column(Modifier.padding(start = 14.dp)) {
                            Text("ایناروبگیر/بذاتوگوشی", style = MaterialTheme.typography.titleLarge)
                            Text("bez2gushi", style = MaterialTheme.typography.labelMedium, color = Muted)
                        }
                    }

                    Panel("دانلود با لینک", Icons.Link) {
                        Text("در توییتر یا یوتیوب «اشتراک‌گذاری» را بزنید، یا لینک را اینجا بچسبانید.", color = Muted)
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it },
                            placeholder = { Text("https://…") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                        )
                        SoftButton("دانلود", Icons.Download) {
                            if (link.contains("http")) {
                                startActivity(
                                    Intent(this@MainActivity, ShareActivity::class.java)
                                        .setAction(Intent.ACTION_SEND)
                                        .setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, link)
                                )
                                link = ""
                            }
                        }
                    }

                    Panel("باز شدن خودکار ایتا", Icons.Send) {
                        if (canOpenEitaa) {
                            Text("فعال است. بعد از دانلود، ایتا خودش باز می‌شود.", color = Muted)
                        } else {
                            Text(
                                "برای این کار اجازه‌ی «نمایش روی برنامه‌های دیگر» لازم است. " +
                                    "بدون آن باید روی اعلان بزنید.",
                                color = Muted,
                            )
                            SoftButton("دادن اجازه", Icons.Open) {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:$packageName"),
                                    )
                                )
                            }
                        }
                    }

                    Panel("موتور دانلود", Icons.Refresh) {
                        Text("نسخه: $version. اگر دانلود از سایتی خراب شد، به‌روز کنید.", color = Muted)
                        SoftButton(if (updating) "در حال به‌روزرسانی…" else "به‌روزرسانی", Icons.Refresh) {
                            if (!updating) {
                                updating = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { Engine.update(applicationContext) }
                                    version = withContext(Dispatchers.IO) { Engine.version(applicationContext) }
                                    updating = false
                                    Toast.makeText(
                                        applicationContext,
                                        if (ok) "موتور به‌روز است" else "به‌روزرسانی ناموفق بود",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    }

                    Panel("سازنده", Icons.User) {
                        Text("حسین شیبه")
                        SoftButton("sheibah.ir", Icons.Open) {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sheibah.ir")))
                        }
                    }

                    Text(
                        "فیلم‌ها در گالری، پوشه‌ی Movies/bez2gushi ذخیره می‌شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }
        }
    }

    @Composable
    private fun Panel(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
        Soft(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(20.dp), tint = Accent)
                    Text(title, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
                }
                content()
            }
        }
    }
}
