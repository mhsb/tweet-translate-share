package ir.sheibah.tweettranslateshare.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.sheibah.tweettranslateshare.queue.ReadingQueue
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.viewmodel.ShareUiState
import ir.sheibah.tweettranslateshare.viewmodel.ShareViewModel
import ir.sheibah.tweettranslateshare.viewmodel.Step
import ir.sheibah.tweettranslateshare.viewmodel.isPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Root: Persian (RTL) layout.
 *  - Manual-translation states are shown as a bottom panel (over the app the tweet came from).
 *  - Everything else is a full screen: home flow or settings.
 */
@Composable
fun TweetShareApp(vm: ShareViewModel) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val state by vm.state.collectAsState()

    // A new tweet arriving while Settings is open takes over the screen.
    val busy = state is ShareUiState.Loading
    LaunchedEffect(busy) { if (busy) showSettings = false }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (state.isPanel && !showSettings) {
            PanelHost(
                state = state,
                transparentBackdrop = false,
                onSubmit = vm::submitManual,
                onDismiss = vm::reset,
            )
        } else {
            AnimatedContent(
                targetState = showSettings,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                label = "root",
            ) { settings ->
                if (settings) {
                    SettingsScreen(onBack = { showSettings = false })
                } else {
                    HomeScreen(vm = vm, onOpenSettings = { showSettings = true })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: ShareViewModel, onOpenSettings: () -> Unit) {
    val state by vm.state.collectAsState()
    var manualInput by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    AppBackground {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text("فرامرزیار", fontWeight = FontWeight.Bold) },
                    actions = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "تنظیمات")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                )
            },
        ) { padding ->
            AnimatedContent(
                targetState = state,
                contentKey = { it::class },
                transitionSpec = {
                    (fadeIn(tween(320)) + slideInVertically(tween(380)) { it / 14 }) togetherWith fadeOut(tween(180))
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                label = "home",
            ) { s ->
                Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    when (s) {
                        ShareUiState.Empty -> HomeTabs(vm = vm, snackbar = snackbar) {
                            EmptyContent(
                                input = manualInput,
                                onInputChange = { manualInput = it },
                                onSubmit = { vm.submit(manualInput) },
                            )
                        }
                        is ShareUiState.Loading -> LoadingContent(s.step)
                        is ShareUiState.Error -> ErrorContent(
                            message = s.message,
                            onRetry = vm::retry,
                            onBack = vm::reset,
                        )
                        // Shown as a bottom panel by TweetShareApp, never as a page.
                        is ShareUiState.AwaitingManual -> LoadingContent(Step.FETCHING)
                        is ShareUiState.Preview -> PreviewContent(
                            state = s,
                            onTranslationChange = vm::updateTranslation,
                            onDescriptionChange = vm::updateDescription,
                            onSignatureChange = vm::updateSignature,
                            onNewTweet = vm::reset,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IconBadge(icon: ImageVector, container: Color, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun EmptyContent(input: String, onInputChange: (String) -> Unit, onSubmit: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Appear(0) { FloatingIconTile(Icons.Filled.Share) }
        Appear(1) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("فرامرزیار", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "ترجمهٔ توییت و ساخت کارت برای ایتا",
                    color = c.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Appear(2) {
            SoftCard {
                Text("توییت را از برنامهٔ ایکس «اشتراک‌گذاری» کنید و این برنامه را انتخاب کنید، یا لینک آن را اینجا بگذارید.")
                AppField(
                    value = input,
                    onValueChange = onInputChange,
                    label = "لینک توییت",
                    placeholder = "https://x.com/…/status/…",
                    singleLine = true,
                    textStyle = TextStyle(textDirection = TextDirection.Ltr, fontSize = 15.sp),
                )
                GradientButton(
                    text = "ترجمه و ساخت کارت",
                    onClick = onSubmit,
                    enabled = input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.AutoMirrored.Filled.Send,
                )
            }
        }
        Appear(3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("۱" to "اشتراک‌گذاری از ایکس", "۲" to "ترجمه و ساخت کارت", "۳" to "ارسال به ایتا")
                    .forEach { (n, label) ->
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(18.dp),
                            color = c.surface.copy(alpha = 0.75f),
                            shadowElevation = 2.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(n, color = c.primary, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    label,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.onSurfaceVariant,
                                )
                            }
                        }
                    }
            }
        }
    }
}

/** Full waiting page (shown when an API key is configured). */
@Composable
private fun LoadingContent(step: Step) {
    val label = when (step) {
        Step.FETCHING -> "در حال دریافت توییت…"
        Step.TRANSLATING -> "در حال ترجمه…"
        Step.RENDERING -> "در حال ساخت تصویر کارت…"
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        PulseLoader(size = 140.dp)
        Spacer(Modifier.height(28.dp))
        AnimatedContent(
            targetState = label,
            transitionSpec = {
                (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 3 }) togetherWith
                    (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
            },
            label = "stepLabel",
        ) { text ->
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "لطفاً چند لحظه صبر کنید",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(28.dp))
        StepTracker(current = step)
    }
}

@Composable
private fun ErrorContent(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Appear(0) {
            SoftCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(Icons.Filled.Warning, container = c.errorContainer, tint = c.error)
                    Text("مشکلی پیش آمد", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = message,
                    color = c.error,
                    style = TextStyle(textDirection = TextDirection.Content, fontSize = 14.sp, lineHeight = 22.sp),
                )
            }
        }
        Appear(1) {
            GradientButton(
                text = "تلاش دوباره",
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Refresh,
            )
        }
        Appear(2) {
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("بازگشت") }
        }
    }
}

/**
 * Manual translation as a bottom panel. In the invisible share receiver ([transparentBackdrop])
 * the panel floats over the app the tweet was shared from.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelHost(
    state: ShareUiState,
    transparentBackdrop: Boolean,
    onSubmit: (raw: String, auto: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    // The invisible share receiver has the sharing app behind it and keeps the backdrop transparent;
    // inside the main app the normal opaque backdrop is painted.
    if (!transparentBackdrop) AppBackground()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.5f),
    ) {
        PanelContent(state = state, onSubmit = onSubmit)
    }
}

@Composable
private fun PanelContent(state: ShareUiState, onSubmit: (raw: String, auto: Boolean) -> Unit) {
    val context = LocalContext.current
    val manual = state as? ShareUiState.AwaitingManual
    // Once the user pressed "send to AI", a plain answer without markers is accepted on return too.
    var sent by rememberSaveable(manual?.prompt) { mutableStateOf(false) }

    // Android lets an app read the clipboard only while its window has focus. This effect lives
    // inside the sheet, so it follows the focus of the panel's own window: every time the user
    // comes back from the AI app, check whether the clipboard now holds the answer.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, manual?.prompt) {
        if (!focused || manual == null) return@LaunchedEffect
        val clip = ShareHelper.readClipboard(context) ?: return@LaunchedEffect
        if (clip.trim() != manual.prompt.trim()) onSubmit(clip, !sent)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(
            targetState = manual,
            contentKey = { it != null },
            transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(150)) },
            modifier = Modifier.animateContentSize(),
            label = "panel",
        ) { m ->
            if (m == null) {
                PanelLoading((state as? ShareUiState.Loading)?.step ?: Step.FETCHING)
            } else {
                PanelReady(
                    state = m,
                    onSend = {
                        sent = true
                        context.findActivity()?.let { ShareHelper.sendToAi(it, m.prompt) }
                    },
                )
            }
        }
    }
}

@Composable
private fun PanelLoading(step: Step) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PulseLoader(size = 84.dp)
        Text(
            if (step == Step.RENDERING) "در حال ساخت کارت…" else "در حال آماده‌سازی توییت…",
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun PanelReady(state: ShareUiState.AwaitingManual, onSend: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ترجمهٔ دستی", style = MaterialTheme.typography.titleLarge)
        state.reason?.let {
            Text(it, color = c.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "پرامپت در کلیپ‌بورد کپی شد. آن را به هوش مصنوعی بفرستید، پاسخ را کپی کنید و به همین‌جا برگردید.",
            color = c.onSurfaceVariant,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        GradientButton(
            text = "ارسال دستی به هوش مصنوعی",
            onClick = onSend,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.AutoMirrored.Filled.Send,
        )
        AnimatedVisibility(visible = state.error != null) {
            Text(
                state.error.orEmpty(),
                color = c.error,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PreviewContent(
    state: ShareUiState.Preview,
    onTranslationChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onSignatureChange: (String) -> Unit,
    onNewTweet: () -> Unit,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val config = state.config

    val cardImage by produceState<ImageBitmap?>(initialValue = null, state.cardFile) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(state.cardFile.absolutePath)?.asImageBitmap()
        }
    }

    // Translation + note + optional tweet URL + signature (always last): the same text is used for the
    // length check, the clipboard and what is sent to Eitaa.
    val caption = state.caption
    val tooLong = caption.length > config.captionLimit
    // When the caption is too long, default to sending the text as a separate message.
    var separate by rememberSaveable { mutableStateOf(true) }
    val sendTextSeparately = tooLong && separate
    val counterColor by animateColorAsState(
        targetValue = if (tooLong) c.error else c.onSurfaceVariant,
        label = "counterColor",
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Appear(0) {
                Surface(
                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 12.dp,
                ) {
                    val image = cardImage
                    if (image != null) {
                        Image(
                            bitmap = image,
                            contentDescription = "کارت توییت",
                            modifier = Modifier.fillMaxWidth(),
                            contentScale = ContentScale.FillWidth,
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }

        if (state.alreadyPersian) {
            item {
                Appear(1) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = c.secondaryContainer,
                    ) {
                        Text(
                            "این توییت فارسی است؛ ترجمه‌ای انجام نشد. می‌توانید متن را دستی ویرایش کنید.",
                            modifier = Modifier.padding(14.dp),
                            color = c.onSecondaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        item {
            Appear(1) {
                SoftCard {
                    AppField(
                        value = state.translation,
                        onValueChange = onTranslationChange,
                        label = "ترجمه فارسی",
                        textStyle = TextStyle(textDirection = TextDirection.Rtl, fontSize = 16.sp),
                        minLines = 4,
                    )
                    AppField(
                        value = state.description,
                        onValueChange = onDescriptionChange,
                        label = "توضیح (اختیاری)",
                        placeholder = "نکته یا توضیح دلخواه شما برای این پست…",
                        textStyle = TextStyle(textDirection = TextDirection.Content, fontSize = 16.sp),
                        minLines = 2,
                    )
                    AppField(
                        value = state.signature,
                        onValueChange = onSignatureChange,
                        label = "امضای کانال",
                        supportingText = "پیش‌فرض از تنظیمات می‌آید؛ اینجا فقط برای همین پست قابل ویرایش است.",
                        textStyle = TextStyle(textDirection = TextDirection.Content, fontSize = 16.sp),
                        minLines = 2,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("طول کل پست", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${caption.length} / ${config.captionLimit}",
                            color = counterColor,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        if (tooLong) {
            item {
                Appear(0) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = c.errorContainer,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "طول متن (${caption.length} نویسه) از حد کپشن (${config.captionLimit}) بیشتر است.",
                                color = c.onErrorContainer,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "ارسال تصویر و متن جداگانه",
                                    modifier = Modifier.weight(1f),
                                    color = c.onErrorContainer,
                                )
                                Switch(checked = separate, onCheckedChange = { separate = it })
                            }
                            if (!separate) {
                                Text("توجه: ممکن است ایتا کپشن طولانی را نپذیرد.", color = c.onErrorContainer)
                            }
                        }
                    }
                }
            }
        }

        item {
            Appear(2) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GradientButton(
                        text = "ارسال به ایتا",
                        icon = Icons.AutoMirrored.Filled.Send,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            context.findActivity()?.let { activity ->
                                // Clipboard always gets the full text, because Eitaa may ignore EXTRA_TEXT.
                                ShareHelper.copyToClipboard(context, caption)
                                ShareHelper.sendToEitaa(
                                    activity = activity,
                                    cardFile = state.cardFile,
                                    photoFiles = state.photoFiles,
                                    text = if (sendTextSeparately) "" else caption,
                                    preferredPackage = config.preferredPackage,
                                    sendPhotosSeparately = config.sendPhotosSeparately,
                                )
                                state.queueId?.let { ReadingQueue.get(context).markSent(it) }
                                if (sendTextSeparately) {
                                    Toast.makeText(context, "متن در کلیپ‌بورد کپی شد؛ در ایتا paste کنید.", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    )
                    TonalButton(
                        text = "کپی متن کامل پست",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            ShareHelper.copyToClipboard(context, caption)
                            Toast.makeText(context, "متن پست کپی شد", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }

        item {
            Appear(3) {
                TextButton(onClick = onNewTweet, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.queueId != null) "بازگشت به صف" else "توییت جدید")
                }
            }
        }
    }
}
