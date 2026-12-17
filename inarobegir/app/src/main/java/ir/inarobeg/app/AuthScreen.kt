package ir.inarobeg.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp

@Composable
fun AuthScreen(vm: AppVm) {
    var mode by remember { mutableIntStateOf(0) } // 0 login, 1 signup, 2 forgot
    var haveLink by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val ltr = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
        Box(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED))))
                .statusBarsPadding().padding(vertical = 40.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.ShoppingCart, null, tint = Color.White, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(8.dp))
                Text("ایناروبگیر", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text("لیست خرید مشترک", color = Color.White.copy(alpha = 0.85f))
            }
        }
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when (mode) { 1 -> "ساخت حساب"; 2 -> "بازیابی رمز"; else -> "ورود" },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
            if (mode == 1) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("نام (برای نمایش به بقیه)") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = email, onValueChange = { email = it }, singleLine = true,
                label = { Text("ایمیل") }, textStyle = ltr, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            if (mode != 2) {
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true,
                    label = { Text("رمز عبور") }, textStyle = ltr, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "پنهان" else "نمایش") } },
                )
            }
            Button(
                onClick = {
                    when (mode) {
                        0 -> vm.signIn(email, pass)
                        1 -> vm.signUp(email, pass, name)
                        else -> vm.forgot(email)
                    }
                },
                enabled = !vm.authBusy && email.isNotBlank() && (mode == 2 || pass.isNotEmpty()),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (vm.authBusy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                else Text(when (mode) { 1 -> "ساخت حساب"; 2 -> "ارسال لینک بازیابی"; else -> "ورود" })
            }
            if (mode == 0) {
                TextButton(onClick = { mode = 1 }) { Text("حساب ندارید؟ ثبت‌نام کنید") }
                TextButton(onClick = { mode = 2 }) { Text("رمزم را فراموش کرده‌ام") }
            } else {
                if (mode == 2) TextButton(onClick = { haveLink = true }) { Text("لینک یا کد بازیابی دارم") }
                TextButton(onClick = { mode = 0 }) { Text("بازگشت به ورود") }
            }
        }
    }
    if (haveLink) PasteLinkDialog(vm) { haveLink = false }
}

@Composable
fun RecoveryScreen(vm: AppVm) {
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("رمز جدید", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("یک رمز تازه برای حسابتان بگذارید؛ بعد خودکار وارد می‌شوید.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("رمز عبور جدید (دست‌کم ۸ نویسه)") },
            modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "پنهان" else "نمایش") } },
        )
        Spacer(Modifier.height(12.dp))
        GradientButton(
            if (vm.authBusy) "…" else "ذخیره و ورود", onClick = { vm.recover(pass) },
            modifier = Modifier.fillMaxWidth(), enabled = !vm.authBusy && pass.length >= 8,
        )
        TextButton(onClick = { vm.cancelRecovery() }) { Text("انصراف") }
    }
}

@Composable
fun PasteLinkDialog(vm: AppVm, onDismiss: () -> Unit) {
    PromptDialog(
        "کد بازیابی", "لینک یا کد", "ادامه",
        hint = "لینکی که ایمیل شده (یا ادمین داده) را اینجا بچسبانید.",
        onConfirm = { s ->
            val t = extractRecoveryToken(s)
            if (t != null) { onDismiss(); vm.startRecovery(t) } else vm.toast("این لینک یا کد درست نیست.")
        },
        onDismiss = onDismiss,
    )
}
