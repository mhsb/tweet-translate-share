package ir.sheibah.tweettranslateshare.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.viewmodel.ShareUiState
import ir.sheibah.tweettranslateshare.viewmodel.ShareViewModel
import ir.sheibah.tweettranslateshare.viewmodel.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Root: Persian (RTL) layout, home flow or settings. */
@Composable
fun TweetShareApp(vm: ShareViewModel) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (showSettings) {
            SettingsScreen(onBack = { showSettings = false })
        } else {
            HomeScreen(vm = vm, onOpenSettings = { showSettings = true })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: ShareViewModel, onOpenSettings: () -> Unit) {
    val state by vm.state.collectAsState()
    var manualInput by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("فرامرزیار") },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "تنظیمات")
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            when (val s = state) {
                ShareUiState.Empty -> EmptyContent(
                    input = manualInput,
                    onInputChange = { manualInput = it },
                    onSubmit = { vm.submit(manualInput) },
                )
                is ShareUiState.Loading -> LoadingContent(s.step)
                is ShareUiState.Error -> ErrorContent(
                    message = s.message,
                    onRetry = vm::retry,
                    onBack = vm::reset,
                )
                is ShareUiState.AwaitingManual -> ManualContent(
                    state = s,
                    onSubmit = vm::submitManual,
                    onBack = vm::reset,
                )
                is ShareUiState.Preview -> PreviewContent(
                    state = s,
                    onTranslationChange = vm::updateTranslation,
                    onNewTweet = vm::reset,
                )
            }
        }
    }
}

@Composable
private fun EmptyContent(input: String, onInputChange: (String) -> Unit, onSubmit: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("یک توییت را از برنامه ایکس با «اشتراک‌گذاری» به این برنامه بفرستید، یا لینک آن را اینجا جای‌گذاری کنید.")
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://x.com/…/status/…") },
            singleLine = true,
        )
        Button(
            onClick = onSubmit,
            enabled = input.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("ترجمه و ساخت کارت")
        }
    }
}

@Composable
private fun LoadingContent(step: Step) {
    val label = when (step) {
        Step.FETCHING -> "در حال دریافت توییت…"
        Step.TRANSLATING -> "در حال ترجمه…"
        Step.RENDERING -> "در حال ساخت تصویر…"
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(label)
    }
}

@Composable
private fun ErrorContent(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = TextStyle(textDirection = TextDirection.Ltr),
        )
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("تلاش دوباره") }
        TextButton(onClick = onBack) { Text("بازگشت") }
    }
}

/** Manual translation (no API key): prompt on the clipboard, send it to any AI, paste the answer back. */
@Composable
private fun ManualContent(
    state: ShareUiState.AwaitingManual,
    onSubmit: (raw: String, auto: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var answer by rememberSaveable { mutableStateOf("") }

    // Android lets an app read the clipboard only while it has focus, so check every time the
    // app gets focus again (the user returns from the AI app after copying the answer). An answer
    // in the exact format continues the flow by itself; the prompt itself and anything else is ignored.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, state.prompt) {
        if (!focused) return@LaunchedEffect
        val clip = ShareHelper.readClipboard(context) ?: return@LaunchedEffect
        if (clip.trim() != state.prompt.trim()) onSubmit(clip, true)
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "کلید API تنظیم نشده؛ ترجمه دستی است.",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        item {
            Text(
                "۱. پرامپت آماده در کلیپ‌بورد کپی شد.\n" +
                    "۲. «ارسال به هوش مصنوعی» را بزنید و برنامهٔ هوش مصنوعی دلخواه را انتخاب کنید.\n" +
                    "۳. پاسخ را کپی کنید و به این برنامه برگردید. اگر قالب پاسخ درست باشد، خودکار ادامه می‌یابد؛ " +
                    "وگرنه آن را در کادر زیر بچسبانید.",
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("@${state.tweet.handle}", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = state.tweet.text,
                        maxLines = 6,
                        style = TextStyle(textDirection = TextDirection.Content, fontSize = 14.sp),
                    )
                }
            }
        }
        item {
            Button(
                onClick = { ShareHelper.sendToAi(context as android.app.Activity, state.prompt) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("ارسال به هوش مصنوعی")
            }
        }
        item {
            OutlinedButton(
                onClick = {
                    ShareHelper.copyToClipboard(context, state.prompt)
                    Toast.makeText(context, "پرامپت دوباره کپی شد", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("کپی دوبارهٔ پرامپت")
            }
        }
        item {
            OutlinedTextField(
                value = answer,
                onValueChange = {
                    answer = it
                    // Pasting a correctly formatted answer here continues by itself.
                    onSubmit(it, true)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("پاسخ هوش مصنوعی") },
                textStyle = TextStyle(textDirection = TextDirection.Content, fontSize = 16.sp),
                minLines = 4,
            )
        }
        state.error?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.error) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        val clip = ShareHelper.readClipboard(context)
                        if (clip == null) {
                            Toast.makeText(context, "کلیپ‌بورد خالی است", Toast.LENGTH_SHORT).show()
                        } else {
                            answer = clip
                            onSubmit(clip, false)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("چسباندن از کلیپ‌بورد")
                }
                Button(
                    onClick = { onSubmit(answer, false) },
                    enabled = answer.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("ادامه")
                }
            }
        }
        item {
            TextButton(onClick = onBack) { Text("بازگشت") }
        }
    }
}

@Composable
private fun PreviewContent(
    state: ShareUiState.Preview,
    onTranslationChange: (String) -> Unit,
    onNewTweet: () -> Unit,
) {
    val context = LocalContext.current
    val config = state.config

    val cardImage by produceState<ImageBitmap?>(initialValue = null, state.cardFile) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(state.cardFile.absolutePath)?.asImageBitmap()
        }
    }

    val urlSuffix = if (config.appendOriginalUrl && state.tweet.url.isNotBlank()) "\n\n${state.tweet.url}" else ""
    // The channel signature always goes last. It is part of the caption everywhere (length check,
    // clipboard, text sent to Eitaa) so the post is identical however it is delivered.
    val signature = config.postSignature.trim()
    val signatureSuffix = if (signature.isNotEmpty()) "\n\n$signature" else ""
    val caption = state.translation + urlSuffix + signatureSuffix
    val tooLong = caption.length > config.captionLimit
    // When the caption is too long, default to sending the text as a separate message.
    var separate by rememberSaveable { mutableStateOf(true) }
    val sendTextSeparately = tooLong && separate

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            val image = cardImage
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = "کارت توییت",
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.FillWidth,
                )
            } else {
                CircularProgressIndicator()
            }
        }

        if (state.alreadyPersian) {
            item { Text("این توییت فارسی است؛ ترجمه‌ای انجام نشد. می‌توانید متن را دستی ویرایش کنید.") }
        }

        item {
            OutlinedTextField(
                value = state.translation,
                onValueChange = onTranslationChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("ترجمه فارسی") },
                textStyle = TextStyle(textDirection = TextDirection.Rtl, fontSize = 16.sp),
                minLines = 4,
            )
        }

        if (tooLong) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "طول متن (${caption.length} نویسه) از حد کپشن (${config.captionLimit}) بیشتر است.",
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("ارسال تصویر و متن جداگانه", modifier = Modifier.weight(1f))
                            Switch(checked = separate, onCheckedChange = { separate = it })
                        }
                        if (!separate) {
                            Text("توجه: ممکن است ایتا کپشن طولانی را نپذیرد.")
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    // Clipboard always gets the full text, because Eitaa may ignore EXTRA_TEXT.
                    ShareHelper.copyToClipboard(context, caption)
                    ShareHelper.sendToEitaa(
                        activity = context as android.app.Activity,
                        cardFile = state.cardFile,
                        photoFiles = state.photoFiles,
                        text = if (sendTextSeparately) "" else caption,
                        preferredPackage = config.preferredPackage,
                        sendPhotosSeparately = config.sendPhotosSeparately,
                    )
                    if (sendTextSeparately) {
                        Toast.makeText(context, "متن در کلیپ‌بورد کپی شد؛ در ایتا paste کنید.", Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("ارسال به ایتا")
            }
        }

        item {
            OutlinedButton(
                onClick = {
                    ShareHelper.copyToClipboard(context, caption)
                    Toast.makeText(context, "ترجمه کپی شد", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("کپی ترجمه")
            }
        }

        item {
            TextButton(onClick = onNewTweet) { Text("توییت جدید") }
        }
    }
}
