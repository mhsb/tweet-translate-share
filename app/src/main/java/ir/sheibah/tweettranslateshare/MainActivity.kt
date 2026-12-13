package ir.sheibah.tweettranslateshare

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import ir.sheibah.tweettranslateshare.queue.ReadingQueue
import ir.sheibah.tweettranslateshare.ui.TweetShareApp
import ir.sheibah.tweettranslateshare.ui.TweetShareTheme
import ir.sheibah.tweettranslateshare.viewmodel.ShareViewModel

class MainActivity : ComponentActivity() {

    private val vm: ShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Resume background translation of queued tweets (reading mode) after a process restart.
        ReadingQueue.get(this)
        enableEdgeToEdge()
        // On rotation the ViewModel already holds the result; only handle the intent on a fresh start.
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            TweetShareTheme {
                TweetShareApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Hand-over from [ShareReceiverActivity] (or a notification): the tweet link arrives as EXTRA_TEXT. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        vm.submit(text)
    }
}
