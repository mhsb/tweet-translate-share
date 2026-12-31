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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
                Surface(Modifier.fillMaxSize()) {
                    val scope = rememberCoroutineScope()
                    var link by remember { mutableStateOf("") }
                    var version by remember { mutableStateOf("…") }
                    var updating by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        version = withContext(Dispatchers.IO) { Engine.version(applicationContext) }
                    }

                    Column(
                        Modifier
                            .statusBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("ویدیویار", style = MaterialTheme.typography.headlineMedium)
                        Text("در توییتر یا یوتیوب «اشتراک‌گذاری» را بزنید و ویدیویار را انتخاب کنید.")

                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it },
                            label = { Text("یا لینک را اینجا بچسبانید") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Button(
                            enabled = link.contains("http"),
                            onClick = {
                                startActivity(
                                    Intent(this@MainActivity, ShareActivity::class.java)
                                        .setAction(Intent.ACTION_SEND)
                                        .setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, link)
                                )
                                link = ""
                            },
                        ) { Text("دانلود") }

                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("باز شدن خودکار ایتا", style = MaterialTheme.typography.titleMedium)
                                if (canOpenEitaa) {
                                    Text("فعال است. بعد از دانلود، ایتا خودش باز می‌شود.")
                                } else {
                                    Text(
                                        "برای اینکه بعد از دانلود ایتا خودش باز شود، اجازه‌ی «نمایش روی " +
                                            "برنامه‌های دیگر» لازم است. بدون آن باید روی اعلان بزنید."
                                    )
                                    Button(onClick = {
                                        startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:$packageName"),
                                            )
                                        )
                                    }) { Text("دادن اجازه") }
                                }
                            }
                        }

                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("موتور دانلود", style = MaterialTheme.typography.titleMedium)
                                Text("نسخه: $version")
                                Text("اگر دانلود از سایتی خراب شد، موتور را به‌روز کنید.")
                                OutlinedButton(
                                    enabled = !updating,
                                    onClick = {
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
                                    },
                                ) { Text(if (updating) "در حال به‌روزرسانی…" else "به‌روزرسانی") }
                            }
                        }

                        Text(
                            "فیلم‌ها در گالری، پوشه‌ی Movies/VideoYar ذخیره می‌شوند.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
