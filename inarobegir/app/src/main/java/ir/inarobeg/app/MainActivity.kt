package ir.inarobeg.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { InaroTheme { InaroApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val f = i?.data?.fragment ?: return
        Regex("join=([a-f0-9]{16,64})").find(f)?.let { vm.onInvite(it.groupValues[1]) }
    }
}

@Composable
fun InaroApp(vm: AppVm) {
    val host = remember { SnackbarHostState() }

    LaunchedEffect(vm.snack) {
        val s = vm.snack ?: return@LaunchedEffect
        val r = host.showSnackbar(
            message = s.text,
            actionLabel = s.label,
            duration = if (s.label != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (r == SnackbarResult.ActionPerformed) s.action?.invoke()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        vm.startPolling()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.stopPolling() }
    BackHandler(enabled = vm.user != null && vm.screen != Screen.Main) { vm.screen = Screen.Main }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            vm.booting -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                CircularProgressIndicator()
            }
            vm.bootError != null -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                Text(vm.bootError ?: "", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { vm.retryBoot() }) { Text("تلاش دوباره") }
            }
            vm.user == null -> AuthScreen(vm)
            else -> Crossfade(targetState = vm.screen, label = "screen") { s ->
                when (s) {
                    Screen.Main -> MainScreen(vm)
                    Screen.History -> HistoryScreen(vm)
                    Screen.Chat -> ChatScreen(vm)
                    Screen.Members -> MembersScreen(vm)
                    Screen.Account -> AccountScreen(vm)
                }
            }
        }
        SnackbarHost(
            host,
            Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp),
        )
    }
}
