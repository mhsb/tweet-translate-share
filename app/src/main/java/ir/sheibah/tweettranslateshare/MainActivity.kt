package ir.sheibah.tweettranslateshare

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import ir.sheibah.tweettranslateshare.ui.TweetShareApp
import ir.sheibah.tweettranslateshare.ui.TweetShareTheme
import ir.sheibah.tweettranslateshare.viewmodel.ShareViewModel

class MainActivity : ComponentActivity() {

    private val vm: ShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On rotation the ViewModel already holds the result; only handle the intent on a fresh start.
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            TweetShareTheme {
                TweetShareApp(vm, onDismissPanel = ::dismissPanel)
            }
        }
    }

    /** The bottom panel was swiped away or backed out of: close the app if it was opened by a share. */
    private fun dismissPanel() {
        val wasShare = vm.fromShare
        vm.reset()
        if (wasShare) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Share target: X/Twitter sends the tweet link as EXTRA_TEXT. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        vm.fromShare = true
        vm.submit(text)
    }
}
