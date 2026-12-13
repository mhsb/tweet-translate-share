package ir.sheibah.tweettranslateshare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.config.ShareMode
import ir.sheibah.tweettranslateshare.queue.Enqueue
import ir.sheibah.tweettranslateshare.queue.ReadingQueue
import ir.sheibah.tweettranslateshare.ui.fa
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.ui.PanelHost
import ir.sheibah.tweettranslateshare.ui.TweetShareTheme
import ir.sheibah.tweettranslateshare.viewmodel.ShareEngine
import ir.sheibah.tweettranslateshare.viewmodel.ShareUiState
import ir.sheibah.tweettranslateshare.viewmodel.isPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Android share target. It is an invisible 1x1 window, so the app the tweet was shared from
 * stays visible and usable. Depending on settings it:
 *  - quick mode (default): works in the background (one replaceable notification) and finally opens
 *    only the share sheet for Eitaa;
 *  - no key / translation failed: shows the manual-translation panel from the bottom;
 *  - quick mode off with a working key: hands the tweet to [MainActivity] (waiting page + preview).
 */
class ShareReceiverActivity : ComponentActivity() {

    companion object {
        /** Tapping the "card is ready" notification: open the share sheet for the finished card. */
        const val ACTION_OPEN_READY = "ir.sheibah.tweettranslateshare.OPEN_READY"
        private const val PREFS = "ui_prefs"
        private const val K_ASKED_NOTIFICATIONS = "asked_notifications"
    }

    private val engine by lazy { ShareEngine.get(this) }

    private var resumed by mutableStateOf(false)
    private var routed by mutableStateOf(false)
    private var done by mutableStateOf(false)
    private var pendingText by mutableStateOf<String?>(null)
    private var readyMode = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* flow does not depend on it */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Invisible: a single pixel in the corner, so nothing covers (or blocks touches on) the app below.
        window.setLayout(1, 1)
        window.setGravity(Gravity.TOP or Gravity.START)
        setContent {
            TweetShareTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ReceiverContent()
                }
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        engine.uiResumed = true
    }

    override fun onPause() {
        resumed = false
        engine.uiResumed = false
        super.onPause()
    }

    private fun handle(intent: Intent?) {
        done = false
        routed = false
        readyMode = false
        pendingText = null
        val action = intent?.action
        if (action == ACTION_OPEN_READY) {
            readyMode = true
            routed = true
            return
        }
        val text = if (action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT) else null
        if (text.isNullOrBlank()) {
            finish()
        } else {
            pendingText = text
        }
    }

    @Composable
    private fun ReceiverContent() {
        val state by engine.state.collectAsState()
        val text = pendingText

        LaunchedEffect(text) {
            if (text == null) return@LaunchedEffect
            val config = withContext(Dispatchers.IO) { AppSettings(this@ShareReceiverActivity).load() }
            route(text, config)
        }

        LaunchedEffect(state, routed, resumed) { onState(state) }

        if (routed && !done && state.isPanel) {
            PanelHost(
                state = state,
                transparentBackdrop = true,
                onSubmit = engine::submitManual,
                onDismiss = ::dismiss,
            )
        }
    }

    private fun route(text: String, config: AppConfig) {
        if (config.mode == ShareMode.READING) {
            // Reading mode: just queue the tweet (translated in the background) and get out of the way.
            val queue = ReadingQueue.get(this)
            val message = when (queue.enqueue(text)) {
                Enqueue.ADDED -> "به صف توییت‌خوانی اضافه شد (${queue.queuedCount().fa()} در صف)"
                Enqueue.DUPLICATE -> "این توییت قبلاً در صف یا بایگانی هست"
                Enqueue.INVALID -> "لینک توییت پیدا نشد"
            }
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            pendingText = null
            done = true
            finish()
            return
        }
        if (config.mode == ShareMode.NORMAL && config.canTranslate) {
            // Normal mode with a working key: the full app shows the waiting page and the preview.
            val intent = Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text)
            startActivity(intent)
            done = true
            finish()
            return
        }
        if (config.quickMode) {
            askNotificationPermissionOnce()
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                Toast.makeText(this, "در حال آماده‌سازی…", Toast.LENGTH_SHORT).show()
            }
        }
        engine.submit(text, quick = config.quickMode, panelHint = !config.canTranslate)
        pendingText = null
        routed = true
    }

    private fun onState(state: ShareUiState) {
        if (!routed || done) return

        if (readyMode) {
            if (state is ShareUiState.Preview) {
                if (resumed) sendAndFinish(state)
            } else {
                done = true
                finish()
            }
            return
        }

        if (state.isPanel) return // the bottom panel is on screen

        if (!engine.quick) {
            // Normal mode: once the panel is done, the full app takes over (render + preview).
            if (state !is ShareUiState.Empty) {
                done = true
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
            return
        }

        when (state) {
            // If the window is not in the foreground now, the engine posted a "ready" notification
            // and this runs again as soon as the window is back.
            is ShareUiState.Preview -> if (resumed) sendAndFinish(state)
            is ShareUiState.Error -> {
                done = true
                finish()
            }
            else -> Unit
        }
    }

    /** The only thing the user sees at the end of quick mode: the share sheet. */
    private fun sendAndFinish(preview: ShareUiState.Preview) {
        done = true
        ShareHelper.sendPost(this, preview)
        engine.notifier.cancel()
        finish()
    }

    private fun dismiss() {
        done = true
        engine.reset()
        finish()
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(K_ASKED_NOTIFICATIONS, false)) return
        prefs.edit().putBoolean(K_ASKED_NOTIFICATIONS, true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
