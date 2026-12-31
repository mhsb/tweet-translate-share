package ir.sheibah.videoyar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The share target: a small bottom panel on top of the app the link came from. */
class ShareActivity : ComponentActivity() {

    private var url: String = ""
    private val processId = "info-" + System.nanoTime()

    private var options by mutableStateOf<List<Quality>?>(null)
    private var status by mutableStateOf("دریافت کیفیت‌ها…")
    private var error by mutableStateOf<String?>(null)

    /** null = no button chosen yet, true = send to Eitaa, false = only download. */
    private var send by mutableStateOf<Boolean?>(null)
    private var started = false

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        url = Regex("""https?://\S+""").find(text)?.value.orEmpty()
        if (url.isEmpty()) {
            Toast.makeText(this, "لینکی پیدا نشد", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { VideoYarTheme { Sheet() } }
        load()
    }

    private fun load() {
        error = null
        options = null
        lifecycleScope.launch {
            try {
                options = Engine.qualities(applicationContext, url, processId) { status = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = friendlyError(e)
            }
        }
    }

    private fun start(quality: Quality) {
        val toEitaa = send ?: return
        if (started) return
        started = true
        DownloadService.start(this, url, quality, toEitaa)
        Toast.makeText(this, "دانلود در پس‌زمینه شروع شد", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        if (isFinishing && options == null) {
            try {
                YoutubeDL.getInstance().destroyProcessById(processId)
            } catch (e: Exception) {
                // Engine not initialised yet: nothing to stop.
            }
        }
        super.onDestroy()
    }

    @Composable
    private fun Sheet() {
        // Only one quality: no need to ask.
        LaunchedEffect(send, options) {
            val list = options
            if (send != null && list != null && list.size == 1) start(list.first())
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { finish() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(
                    Modifier.navigationBarsPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val message = error
                    if (message != null) {
                        Text(message, color = MaterialTheme.colorScheme.error)
                        Row {
                            Button(onClick = { load() }) { Text("تلاش دوباره") }
                            TextButton(onClick = { finish() }) { Text("بستن") }
                        }
                    } else {
                        Choice("ارسال به ایتا", true)
                        Choice("فقط دانلود", false)
                        if (options == null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    status,
                                    Modifier.padding(start = 8.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** A main button, with the quality buttons next to it once it is chosen. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Choice(label: String, value: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val modifier = Modifier.width(132.dp)
            if (send == value) {
                Button(onClick = {}, modifier = modifier) { Text(label) }
            } else {
                OutlinedButton(onClick = { send = value }, modifier = modifier) { Text(label) }
            }
            val list = options
            if (send == value && list != null && list.size > 1) {
                FlowRow(
                    Modifier.weight(1f).padding(start = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    list.forEach { quality ->
                        OutlinedButton(
                            onClick = { start(quality) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    if (quality.res > 0) "${quality.res}p" else "بهترین",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(sizeLabel(quality), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
