package ir.sheibah.tweettranslateshare.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import ir.sheibah.tweettranslateshare.config.ApiFormat
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.config.DEFAULT_PROMPT
import ir.sheibah.tweettranslateshare.translation.LlmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()

    var form by remember { mutableStateOf<AppConfig?>(null) }
    var limitText by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { settings.load() }
        form = loaded
        limitText = loaded.captionLimit.toString()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تنظیمات") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                    }
                },
            )
        },
    ) { padding ->
        val f = form
        if (f == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("سرویس ترجمه (کلید و آدرس از فروشنده/پروکسی شما)", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = f.baseUrl,
                    onValueChange = { form = f.copy(baseUrl = it) },
                    label = { Text("Base URL (مثلاً https://example.ir/v1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(textDirection = TextDirection.Ltr),
                )

                Text("فرمت API")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = f.apiFormat == ApiFormat.OPENAI,
                        onClick = { form = f.copy(apiFormat = ApiFormat.OPENAI) },
                        label = { Text("OpenAI-compatible") },
                    )
                    FilterChip(
                        selected = f.apiFormat == ApiFormat.ANTHROPIC,
                        onClick = { form = f.copy(apiFormat = ApiFormat.ANTHROPIC) },
                        label = { Text("Anthropic-compatible") },
                    )
                }

                OutlinedTextField(
                    value = f.apiKey,
                    onValueChange = { form = f.copy(apiKey = it) },
                    label = { Text("کلید API") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(textDirection = TextDirection.Ltr),
                )

                OutlinedTextField(
                    value = f.model,
                    onValueChange = { form = f.copy(model = it) },
                    label = { Text("نام مدل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(textDirection = TextDirection.Ltr),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = f.extraHeaderName,
                        onValueChange = { form = f.copy(extraHeaderName = it) },
                        label = { Text("نام هدر اضافی") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = TextStyle(textDirection = TextDirection.Ltr),
                    )
                    OutlinedTextField(
                        value = f.extraHeaderValue,
                        onValueChange = { form = f.copy(extraHeaderValue = it) },
                        label = { Text("مقدار هدر") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = TextStyle(textDirection = TextDirection.Ltr),
                    )
                }

                OutlinedTextField(
                    value = f.translationPrompt,
                    onValueChange = { form = f.copy(translationPrompt = it) },
                    label = { Text("پرامپت ترجمه") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                )
                OutlinedButton(
                    onClick = { form = f.copy(translationPrompt = DEFAULT_PROMPT) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("بازگردانی پرامپت پیش‌فرض") }

                HorizontalSwitch("کارت تیره", f.darkCard) { form = f.copy(darkCard = it) }
                HorizontalSwitch("ارسال عکس‌های توییت جداگانه", f.sendPhotosSeparately) {
                    form = f.copy(sendPhotosSeparately = it)
                }
                HorizontalSwitch("افزودن لینک اصلی توییت به کپشن", f.appendOriginalUrl) {
                    form = f.copy(appendOriginalUrl = it)
                }

                OutlinedTextField(
                    value = f.postSignature,
                    onValueChange = { form = f.copy(postSignature = it) },
                    label = { Text("امضای انتهای پست (لینک کانال، لینک جوین و…)") },
                    supportingText = { Text("در انتهای کپشن ایتا اضافه می‌شود؛ خالی = چیزی اضافه نمی‌شود.") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    textStyle = TextStyle(textDirection = TextDirection.Content),
                )

                OutlinedTextField(
                    value = f.preferredPackage,
                    onValueChange = { form = f.copy(preferredPackage = it) },
                    label = { Text("نام پکیج ترجیحی برای ایتا (خالی = انتخاب‌گر)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(textDirection = TextDirection.Ltr),
                )

                OutlinedTextField(
                    value = limitText,
                    onValueChange = { text ->
                        limitText = text.filter { it.isDigit() }.take(5)
                    },
                    label = { Text("حد طول کپشن (نویسه)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = {
                        val limit = limitText.toIntOrNull()?.coerceIn(100, 4096) ?: 1000
                        settings.save(f.copy(captionLimit = limit))
                        limitText = limit.toString()
                        Toast.makeText(context, "ذخیره شد", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("ذخیره") }

                OutlinedButton(
                    onClick = {
                        testing = true
                        testResult = null
                        scope.launch {
                            testResult = runCatching { LlmClient.testConnection(f) }
                                .fold(
                                    onSuccess = { "موفق. پاسخ مدل:\n$it" },
                                    onFailure = { "خطا:\n${it.message ?: it.javaClass.simpleName}" },
                                )
                            testing = false
                        }
                    },
                    enabled = !testing,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (testing) "در حال تست…" else "تست اتصال") }

                testResult?.let { Text(it, style = TextStyle(textDirection = TextDirection.Ltr)) }
            }
        }
    }
}

@Composable
private fun HorizontalSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
