package ir.sheibah.videoyar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The share target: a few floating buttons on top of the app the link came from. */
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
        // Only as big as its buttons: the rest of the screen stays visible and touchable.
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.setGravity(Gravity.BOTTOM)
        setContent { VideoYarTheme { Floating() } }
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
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
    private fun Floating() {
        // Only one quality: no need to ask.
        LaunchedEffect(send, options) {
            val list = options
            if (send != null && list != null && list.size == 1) start(list.first())
        }
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Soft(Modifier.size(36.dp), CircleShape, onClick = { finish() }) {
                Icon(Icons.Close, "بستن", Modifier.size(18.dp), tint = Muted)
            }
            val message = error
            if (message != null) {
                Soft(Modifier.fillMaxWidth()) {
                    Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                }
                SoftButton("تلاش دوباره", Icons.Refresh) { load() }
            } else {
                Choice("ارسال به ایتا", Icons.Send, true)
                Choice("فقط دانلود", Icons.Download, false)
                if (options == null) {
                    Soft(shape = RoundedCornerShape(50)) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                            Text(status, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    /** A main button, with the quality buttons next to it once it is chosen. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Choice(label: String, icon: ImageVector, value: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SoftButton(label, icon, Modifier.width(150.dp), selected = send == value) { send = value }
            if (send == value) {
                // Presets can be tapped right away; real sizes replace them when they arrive.
                val list = options ?: PRESETS
                if (options == null || list.size > 1) {
                    FlowRow(
                        Modifier.weight(1f).padding(start = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        list.forEach { quality ->
                            Soft(shape = RoundedCornerShape(14.dp), onClick = { start(quality) }) {
                                Column(
                                    Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        if (quality.res > 0) "${quality.res}p" else "بهترین",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        if (options == null) "…" else sizeLabel(quality),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
