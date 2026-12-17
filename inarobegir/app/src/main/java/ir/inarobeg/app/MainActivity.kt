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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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

    override fun onStart() {
        super.onStart()
        AppState.foreground = true
    }

    override fun onStop() {
        AppState.foreground = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val f = i?.data?.fragment ?: return
        Regex("join=([a-f0-9]{16,64})").find(f)?.let { vm.onInvite(it.groupValues[1]) }
        if ("type=recovery" in f) extractRecoveryToken(f)?.let { vm.startRecovery(it) }
    }
}

private val TABS = listOf(Screen.Main, Screen.Chat, Screen.Report, Screen.History)

@Composable
fun InaroApp(vm: AppVm) {
    val host = remember { SnackbarHostState() }
    val imeUp = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(vm.snack) {
        val s = vm.snack ?: return@LaunchedEffect
        val r = host.showSnackbar(
            message = s.text,
            actionLabel = s.label,
            duration = if (s.label != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (r == SnackbarResult.ActionPerformed) s.action?.invoke()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.startPolling() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.stopPolling() }
    BackHandler(enabled = vm.user != null && vm.screen != Screen.Main) { vm.screen = Screen.Main }

    val loggedIn = !vm.booting && vm.bootError == null && vm.user != null
    val showNav = loggedIn && vm.screen in TABS && !imeUp

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                vm.booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                vm.bootError != null -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(vm.bootError ?: "", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { vm.retryBoot() }) { Text("تلاش دوباره") }
                }
                vm.recoveryToken != null -> RecoveryScreen(vm)
                vm.user == null -> AuthScreen(vm)
                else -> Crossfade(targetState = vm.screen, label = "screen") { s ->
                    when (s) {
                        Screen.Main -> MainScreen(vm)
                        Screen.Chat -> ChatScreen(vm)
                        Screen.Report -> ReportScreen(vm)
                        Screen.History -> HistoryScreen(vm)
                        Screen.Members -> MembersScreen(vm)
                        Screen.Account -> AccountScreen(vm)
                        Screen.Admin -> AdminScreen(vm)
                    }
                }
            }
            SnackbarHost(
                host,
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = if (vm.screen == Screen.Main || vm.screen == Screen.Chat) 84.dp else 16.dp),
            )
        }
        if (showNav) {
            NavigationBar {
                TABS.forEach { s ->
                    NavigationBarItem(
                        selected = vm.screen == s,
                        onClick = { vm.go(s) },
                        icon = {
                            when (s) {
                                Screen.Main -> Icon(Icons.Filled.ShoppingCart, null)
                                Screen.Chat -> BadgedBox(badge = { if (vm.unread > 0) Badge { Text(faDigits(vm.unread.toString())) } }) {
                                    Icon(Icons.Filled.Email, null)
                                }
                                Screen.Report -> Icon(BarChartIcon, null)
                                else -> Icon(Icons.Filled.DateRange, null)
                            }
                        },
                        label = {
                            Text(
                                when (s) {
                                    Screen.Main -> "لیست"
                                    Screen.Chat -> "گفتگو"
                                    Screen.Report -> "گزارش"
                                    else -> "تاریخچه"
                                }
                            )
                        },
                    )
                }
            }
        }
    }
}
