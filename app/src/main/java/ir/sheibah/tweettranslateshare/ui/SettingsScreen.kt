package ir.sheibah.tweettranslateshare.ui

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ir.sheibah.tweettranslateshare.config.ApiFormat
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.config.DEFAULT_PROMPT
import ir.sheibah.tweettranslateshare.config.ShareMode
import ir.sheibah.tweettranslateshare.translation.LlmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Ltr = TextStyle(textDirection = TextDirection.Ltr)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme

    var form by remember { mutableStateOf<AppConfig?>(null) }
    var limitText by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { settings.load() }
        form = loaded
        limitText = loaded.captionLimit.toString()
    }

    // Every change is saved as soon as it is made (short debounce while typing), and once more
    // when leaving the screen, so nothing typed in the last moments is lost.
    var loadedOnce by remember { mutableStateOf(false) }
    var savedHint by remember { mutableStateOf(false) }
    val latestForm by rememberUpdatedState(form)
    val latestLimit by rememberUpdatedState(limitText)
    LaunchedEffect(form, limitText) {
        val f = form ?: return@LaunchedEffect
        if (!loadedOnce) {
            loadedOnce = true
            return@LaunchedEffect
        }
        delay(350)
        val limit = limitText.toIntOrNull()?.coerceIn(100, 4096) ?: 1000
        withContext(Dispatchers.IO) { settings.save(f.copy(captionLimit = limit)) }
        savedHint = true
        delay(1500)
        savedHint = false
    }
    DisposableEffect(Unit) {
        onDispose {
            val f = latestForm
            if (f != null && loadedOnce) {
                val limit = latestLimit.toIntOrNull()?.coerceIn(100, 4096) ?: 1000
                settings.save(f.copy(captionLimit = limit))
            }
        }
    }

    AppBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { Text("تنظیمات", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Appear(0) {
                        SettingsSection(
                            title = "حالت دریافت توییت",
                            subtitle = "وقتی توییتی را از ایکس به اشتراک می‌گذارید، برنامه چه کند؟",
                        ) {
                            ModeOption(
                                title = "حالت سرعتی",
                                body = "ترجمه و ساخت کارت در پشت‌صحنه انجام می‌شود، یک نوتیفیکیشن مرحله‌ها را نشان می‌دهد و در پایان فقط پنجرهٔ ارسال به ایتا باز می‌شود.",
                                selected = f.mode == ShareMode.QUICK,
                            ) { form = f.copy(mode = ShareMode.QUICK) }
                            ModeOption(
                                title = "حالت عادی",
                                body = "همهٔ مراحل در صفحهٔ برنامه نشان داده می‌شود و می‌توانید ترجمه، توضیح و امضا را پیش از ارسال ویرایش کنید.",
                                selected = f.mode == ShareMode.NORMAL,
                            ) { form = f.copy(mode = ShareMode.NORMAL) }
                            ModeOption(
                                title = "حالت توییت‌خوانی (پیش‌فرض)",
                                body = "توییت‌ها فقط به صف اضافه و در پس‌زمینه ترجمه می‌شوند. بعد از پایان مطالعه به برنامه سر بزنید و هر کدام را به ایتا بفرستید، بایگانی کنید یا حذف کنید.",
                                selected = f.mode == ShareMode.READING,
                            ) { form = f.copy(mode = ShareMode.READING) }
                        }
                    }

                    Appear(1) {
                        SettingsSection(
                            title = "سرویس ترجمه",
                            subtitle = "کلید و آدرس از فروشنده یا پروکسی شماست. اگر خالی بماند یا کار نکند، ترجمهٔ دستی با هوش مصنوعی فعال می‌شود.",
                        ) {
                            AppField(
                                value = f.baseUrl,
                                onValueChange = { form = f.copy(baseUrl = it) },
                                label = "Base URL (مثلاً https://example.ir/v1)",
                                singleLine = true,
                                textStyle = Ltr,
                            )

                            Text("فرمت API", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = f.apiFormat == ApiFormat.OPENAI,
                                    onClick = { form = f.copy(apiFormat = ApiFormat.OPENAI) },
                                    label = { Text("OpenAI-compatible") },
                                    shape = RoundedCornerShape(12.dp),
                                )
                                FilterChip(
                                    selected = f.apiFormat == ApiFormat.ANTHROPIC,
                                    onClick = { form = f.copy(apiFormat = ApiFormat.ANTHROPIC) },
                                    label = { Text("Anthropic-compatible") },
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }

                            AppField(
                                value = f.apiKey,
                                onValueChange = { form = f.copy(apiKey = it) },
                                label = "کلید API",
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                textStyle = Ltr,
                            )
                            AppField(
                                value = f.model,
                                onValueChange = { form = f.copy(model = it) },
                                label = "نام مدل",
                                singleLine = true,
                                textStyle = Ltr,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppField(
                                    value = f.extraHeaderName,
                                    onValueChange = { form = f.copy(extraHeaderName = it) },
                                    label = "نام هدر اضافی",
                                    singleLine = true,
                                    textStyle = Ltr,
                                    modifier = Modifier.weight(1f),
                                )
                                AppField(
                                    value = f.extraHeaderValue,
                                    onValueChange = { form = f.copy(extraHeaderValue = it) },
                                    label = "مقدار هدر",
                                    singleLine = true,
                                    textStyle = Ltr,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            TonalButton(
                                text = if (testing) "در حال تست…" else "تست اتصال",
                                enabled = !testing,
                                modifier = Modifier.fillMaxWidth(),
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
                            )
                            testResult?.let {
                                Text(
                                    it,
                                    style = TextStyle(textDirection = TextDirection.Ltr),
                                    modifier = Modifier.animateContentSize(),
                                )
                            }
                        }
                    }

                    Appear(1) {
                        SettingsSection(title = "پرامپت ترجمه") {
                            AppField(
                                value = f.translationPrompt,
                                onValueChange = { form = f.copy(translationPrompt = it) },
                                label = "پرامپت ترجمه",
                                minLines = 4,
                            )
                            OutlinedButton(
                                onClick = { form = f.copy(translationPrompt = DEFAULT_PROMPT) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                            ) { Text("بازگردانی پرامپت پیش‌فرض") }
                        }
                    }

                    Appear(2) {
                        SettingsSection(title = "کپشن و امضا") {
                            AppField(
                                value = f.postSignature,
                                onValueChange = { form = f.copy(postSignature = it) },
                                label = "امضای پیش‌فرض کانال (لینک کانال، لینک جوین و…)",
                                supportingText = "در انتهای هر پست می‌آید و در صفحهٔ پیش‌نمایش برای همان پست قابل ویرایش است. خالی = چیزی اضافه نمی‌شود.",
                                minLines = 2,
                                textStyle = TextStyle(textDirection = TextDirection.Content),
                            )
                            AppField(
                                value = f.noteLabel,
                                onValueChange = { form = f.copy(noteLabel = it) },
                                label = "عبارت پیش از توضیح (مثلاً پ.ن.)",
                                supportingText = "اگر در پیش‌نمایش «توضیح» بنویسید، این عبارت قبل از آن می‌آید. خالی = چیزی اضافه نمی‌شود.",
                                singleLine = true,
                                textStyle = TextStyle(textDirection = TextDirection.Content),
                            )
                            SwitchRow("افزودن لینک اصلی توییت به کپشن", f.appendOriginalUrl) {
                                form = f.copy(appendOriginalUrl = it)
                            }
                            AppField(
                                value = limitText,
                                onValueChange = { text -> limitText = text.filter { it.isDigit() }.take(5) },
                                label = "حد طول کپشن (نویسه)",
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                    }

                    Appear(3) {
                        SettingsSection(title = "کارت و ارسال") {
                            SwitchRow("کارت تیره", f.darkCard) { form = f.copy(darkCard = it) }
                            SwitchRow("ارسال عکس‌های توییت جداگانه", f.sendPhotosSeparately) {
                                form = f.copy(sendPhotosSeparately = it)
                            }
                            AppField(
                                value = f.preferredPackage,
                                onValueChange = { form = f.copy(preferredPackage = it) },
                                label = "نام پکیج ترجیحی برای ایتا (خالی = انتخاب‌گر)",
                                singleLine = true,
                                textStyle = Ltr,
                            )
                        }
                    }

                    Text(
                        if (savedHint) "ذخیره شد ✓" else "تغییرات به‌محض ایجاد، خودکار ذخیره می‌شوند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (savedHint) c.primary else c.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Keeps the last field clear of the navigation bar when scrolled to the end.
                    Box(Modifier.padding(bottom = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    subtitle: String? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    SoftCard {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(label, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun ModeOption(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (selected) c.primaryContainer else c.surfaceVariant.copy(alpha = 0.5f),
        label = "modeBackground",
    )
    val shape = RoundedCornerShape(16.dp)
    Surface(shape = shape, color = container, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(body, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
    }
}
