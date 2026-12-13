package ir.sheibah.tweettranslateshare.ui

import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.sheibah.tweettranslateshare.queue.BatchPrompt
import ir.sheibah.tweettranslateshare.queue.BatchTranslation
import ir.sheibah.tweettranslateshare.queue.Bucket
import ir.sheibah.tweettranslateshare.queue.ItemStatus
import ir.sheibah.tweettranslateshare.queue.QueueItem
import ir.sheibah.tweettranslateshare.queue.ReadingQueue
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.viewmodel.ShareViewModel
import ir.sheibah.tweettranslateshare.viewmodel.composeTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Persian digits for counters. */
fun Int.fa(): String = toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

/**
 * Home of the app when nothing is being processed: reading queue, archive and the "new link" form.
 * [newLinkContent] is the existing paste-a-link screen.
 */
@Composable
fun HomeTabs(vm: ShareViewModel, snackbar: SnackbarHostState, newLinkContent: @Composable () -> Unit) {
    val items by vm.queue.items.collectAsState()
    val queued = items.filter { it.bucket == Bucket.QUEUE }.sortedBy { it.addedAt }
    val archived = items.filter { it.bucket == Bucket.ARCHIVE }.sortedByDescending { it.addedAt }
    var tab by rememberSaveable { mutableIntStateOf(if (queued.isNotEmpty()) 0 else 2) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var batch by remember { mutableStateOf<BatchPrompt?>(null) }

    Column(Modifier.fillMaxSize()) {
        SegmentedTabs(
            selected = tab,
            labels = listOf("صف انتظار (${queued.size.fa()})", "بایگانی (${archived.size.fa()})", "لینک جدید"),
            onSelect = { tab = it },
        )
        Spacer(Modifier.size(12.dp))
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
            modifier = Modifier.fillMaxSize(),
            label = "homeTabs",
        ) { t ->
            when (t) {
                0 -> ItemList(
                    items = queued,
                    inArchive = false,
                    vm = vm,
                    snackbar = snackbar,
                    scope = scope,
                    header = {
                        QueueHeader(
                            queue = vm.queue,
                            items = queued,
                            onTranslateAll = {
                                scope.launch {
                                    val prompt = vm.queue.batchPrompt() ?: return@launch
                                    ShareHelper.copyToClipboard(context, prompt.prompt)
                                    batch = prompt
                                }
                            },
                        )
                    },
                )
                1 -> ItemList(
                    items = archived,
                    inArchive = true,
                    vm = vm,
                    snackbar = snackbar,
                    scope = scope,
                    header = {},
                )
                else -> newLinkContent()
            }
        }
    }

    batch?.let { BatchSheet(batch = it, queue = vm.queue, onClose = { batch = null }) }
}

@Composable
fun SegmentedTabs(selected: Int, labels: List<String>, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surfaceVariant.copy(alpha = 0.6f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val isSelected = index == selected
            val bg by animateColorAsState(if (isSelected) c.surface else Color.Transparent, label = "tabBg")
            val fg by animateColorAsState(if (isSelected) c.primary else c.onSurfaceVariant, label = "tabFg")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = fg,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QueueHeader(queue: ReadingQueue, items: List<QueueItem>, onTranslateAll: () -> Unit) {
    val manual = items.count { it.status == ItemStatus.NEEDS_MANUAL }
    val failed = items.count { it.status == ItemStatus.NEEDS_MANUAL || it.status == ItemStatus.ERROR }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (items.isNotEmpty()) {
            Text(
                "کارت را به راست بکشید تا بایگانی شود و به چپ بکشید تا حذف شود.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (manual > 0) {
            GradientButton(
                text = "ترجمه همه (${manual.fa()})",
                icon = Icons.AutoMirrored.Filled.Send,
                modifier = Modifier.fillMaxWidth(),
                onClick = onTranslateAll,
            )
        }
        if (failed > 0) {
            TonalButton(
                text = "تلاش خودکار دوباره",
                modifier = Modifier.fillMaxWidth(),
                onClick = queue::retryAllFailed,
            )
        }
    }
}

@Composable
private fun ItemList(
    items: List<QueueItem>,
    inArchive: Boolean,
    vm: ShareViewModel,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    header: @Composable () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "header") { header() }
        if (items.isEmpty()) {
            item(key = "empty") {
                SoftCard {
                    Text(
                        if (inArchive) "بایگانی خالی است." else "صف خالی است. در حالت توییت‌خوانی، هر توییتی را از ایکس به اشتراک بگذارید تا اینجا بیاید.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(items, key = { it.id }) { item ->
            SwipeRow(
                item = item,
                inArchive = inArchive,
                vm = vm,
                snackbar = snackbar,
                scope = scope,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

/**
 * Swipe to the right: archive (or restore, inside the archive). Swipe to the left: delete.
 * The drag is tracked in physical pixels, so "right" and "left" do not depend on the RTL layout.
 * The action's icon and title appear under the card from the first pixel of the drag, grow and
 * change colour once the threshold is passed (releasing then performs the action).
 * Both actions can be undone from the snackbar.
 */
@Composable
private fun SwipeRow(
    item: QueueItem,
    inArchive: Boolean,
    vm: ShareViewModel,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    modifier: Modifier,
) {
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val rowScope = rememberCoroutineScope()
    val threshold = width * 0.3f

    fun perform(archiveSide: Boolean) {
        val old = when {
            archiveSide && inArchive -> vm.queue.restore(item.id)
            archiveSide -> vm.queue.archive(item.id)
            else -> vm.queue.delete(item.id)
        } ?: return
        val message = when {
            archiveSide && inArchive -> "به صف برگشت"
            archiveSide -> "به بایگانی رفت"
            else -> "حذف شد"
        }
        // Launched on the screen's scope: this row leaves the list and its own scope ends with it.
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message = message, actionLabel = "واگرد", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) vm.queue.reinsert(old)
        }
    }

    Box(modifier = modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        SwipeHint(offset = offset, threshold = threshold, inArchive = inArchive, modifier = Modifier.matchParentSize())
        Box(
            modifier = Modifier
                .absoluteOffset { IntOffset(offset.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta -> offset += delta },
                    onDragStopped = { velocity ->
                        val commitRight = offset > threshold || (offset > 0f && velocity > 2500f)
                        val commitLeft = offset < -threshold || (offset < 0f && velocity < -2500f)
                        when {
                            commitRight || commitLeft -> {
                                animate(offset, if (commitRight) width else -width, animationSpec = tween(160)) { v, _ -> offset = v }
                                perform(archiveSide = commitRight)
                                // If the action did not remove the row, bring it back.
                                animate(offset, 0f, animationSpec = tween(200)) { v, _ -> offset = v }
                            }
                            else -> animate(offset, 0f, animationSpec = tween(200)) { v, _ -> offset = v }
                        }
                    },
                ),
        ) {
            QueueCard(item = item, vm = vm)
        }
    }
}

@Composable
private fun SwipeHint(offset: Float, threshold: Float, inArchive: Boolean, modifier: Modifier) {
    if (offset == 0f) return
    val c = MaterialTheme.colorScheme
    val archiveSide = offset > 0f // swiping right reveals the left edge
    val progress = (abs(offset) / threshold).coerceIn(0f, 1f)
    val armed = abs(offset) >= threshold
    val base = if (archiveSide) c.primaryContainer else c.errorContainer
    val strong = if (archiveSide) c.primary else c.error
    val bg = lerp(base.copy(alpha = 0.45f), if (armed) strong.copy(alpha = 0.9f) else base, progress)
    val fg = if (armed) (if (archiveSide) c.onPrimary else c.onError) else (if (archiveSide) c.onPrimaryContainer else c.onErrorContainer)
    val label = when {
        !archiveSide -> "حذف"
        inArchive -> "بازگرداندن به صف"
        else -> "بایگانی"
    }
    val icon = when {
        !archiveSide -> Icons.Filled.Delete
        inArchive -> Icons.Filled.Refresh
        else -> Icons.Filled.Done
    }
    // Absolute left/right placement: layout direction is forced to LTR inside the hint.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(24.dp))
                .background(bg)
                .padding(horizontal = 24.dp),
            contentAlignment = if (archiveSide) Alignment.CenterStart else Alignment.CenterEnd,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer {
                    val s = 0.7f + 0.3f * progress
                    scaleX = s
                    scaleY = s
                    alpha = 0.4f + 0.6f * progress
                },
            ) {
                if (!archiveSide) {
                    Text(label, color = fg, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Icon(icon, contentDescription = null, tint = fg)
                } else {
                    Icon(icon, contentDescription = null, tint = fg)
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = fg, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun QueueCard(item: QueueItem, vm: ShareViewModel) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    val tweet = item.tweet
    val busy = item.status == ItemStatus.PENDING || item.status == ItemStatus.PROCESSING

    SoftCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val (label, container, content) = when (item.status) {
                ItemStatus.PENDING -> Triple("در انتظار ترجمه", c.surfaceVariant, c.onSurfaceVariant)
                ItemStatus.PROCESSING -> Triple("در حال ترجمه…", c.secondaryContainer, c.onSecondaryContainer)
                ItemStatus.TRANSLATED -> Triple("آمادهٔ ارسال", c.primaryContainer, c.onPrimaryContainer)
                ItemStatus.NEEDS_MANUAL -> Triple("منتظر ترجمهٔ دستی", c.tertiaryContainer, c.onTertiaryContainer)
                ItemStatus.ERROR -> Triple("خطا", c.errorContainer, c.onErrorContainer)
            }
            StatusChip(label, container, content, showProgress = busy)
            if (item.sentAt != null) StatusChip("ارسال‌شده", c.surfaceVariant, c.onSurfaceVariant, showProgress = false)
            Spacer(Modifier.weight(1f))
            if (tweet != null && tweet.handle.isNotBlank()) {
                Text(
                    "@${tweet.handle}",
                    style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        Text(
            text = tweet?.text ?: item.input,
            style = TextStyle(fontSize = 14.sp, textDirection = TextDirection.Content),
            color = c.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (item.status == ItemStatus.TRANSLATED && tweet != null) {
            val main = if (item.needMain) item.trMain else tweet.text
            val quote = if (item.needQuote) item.trQuote else tweet.quote?.text.orEmpty()
            val parent = if (item.needParent) item.trParent else tweet.parent?.text.orEmpty()
            Text(
                text = composeTranslation(tweet, main, quote, parent, item.trAuthor, item.trParentAuthor),
                style = TextStyle(fontSize = 16.sp, textDirection = TextDirection.Content),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        }

        item.message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == ItemStatus.ERROR) c.error else c.onSurfaceVariant,
            )
        }

        when (item.status) {
            ItemStatus.TRANSLATED -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton(
                    text = if (sending) "در حال ساخت کارت…" else "ارسال به ایتا",
                    icon = Icons.AutoMirrored.Filled.Send,
                    enabled = !sending,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        sending = true
                        scope.launch {
                            try {
                                val preview = vm.previewFor(item)
                                val activity = context.findActivity()
                                if (preview != null && activity != null) {
                                    ShareHelper.sendPost(activity, preview)
                                    vm.queue.markSent(item.id)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Toast.makeText(context, "ساخت کارت ناموفق بود: ${e.message.orEmpty().take(80)}", Toast.LENGTH_LONG).show()
                            } finally {
                                sending = false
                            }
                        }
                    },
                )
                TonalButton(text = "ویرایش", onClick = { vm.openQueued(item) })
            }
            ItemStatus.NEEDS_MANUAL, ItemStatus.ERROR -> TonalButton(
                text = "تلاش دوباره",
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.queue.retry(item.id) },
            )
            else -> Unit
        }
    }
}

@Composable
private fun StatusChip(text: String, container: Color, content: Color, showProgress: Boolean) {
    Surface(shape = RoundedCornerShape(50), color = container) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showProgress) {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp, color = content)
                Spacer(Modifier.width(6.dp))
            }
            Text(text, color = content, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * "Translate all": the JSON prompt is already on the clipboard. The user sends it to an AI app,
 * copies the JSON answer and returns; the answer is picked up from the clipboard (or pasted).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchSheet(batch: BatchPrompt, queue: ReadingQueue, onClose: () -> Unit) {
    val context = LocalContext.current
    var answer by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    fun apply(raw: String, auto: Boolean) {
        if (raw.isBlank() || raw.contains(BatchTranslation.SENTINEL)) return // empty, or the prompt itself
        val result = queue.applyBatch(raw, batch.ids)
        if (result == null) {
            if (!auto) message = "پاسخ JSON معتبر پیدا نشد؛ مطمئن شوید کل آرایهٔ JSON را کپی کرده‌اید."
            return
        }
        val remaining = batch.ids.count { queue.get(it)?.status == ItemStatus.NEEDS_MANUAL }
        when {
            remaining == 0 -> {
                Toast.makeText(context, "همهٔ توییت‌ها ترجمه شدند", Toast.LENGTH_SHORT).show()
                onClose()
            }
            result.applied > 0 ->
                message = "${result.applied.fa()} توییت ترجمه شد و ${remaining.fa()} مورد در پاسخ نبود یا ناقص بود. دوباره بچسبانید یا بعداً «ترجمه همه» را بزنید."
            !auto -> message = "هیچ‌کدام از توییت‌ها در پاسخ پیدا نشد؛ شمارهٔ id باید با ورودی یکی باشد."
        }
    }

    // Back from the AI app: the window regains focus and the clipboard may now hold the answer.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        val clip = ShareHelper.readClipboard(context) ?: return@LaunchedEffect
        apply(clip, auto = true)
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("ترجمهٔ دستی همهٔ توییت‌ها", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "پرامپت همراه ${batch.ids.size.fa()} توییت (به‌صورت JSON) در کلیپ‌بورد کپی شد. آن را به یک هوش مصنوعی بفرستید، پاسخ JSON را کپی کنید و به اینجا برگردید؛ پاسخ خودکار جایگذاری می‌شود.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GradientButton(
                text = "ارسال به هوش مصنوعی",
                icon = Icons.AutoMirrored.Filled.Send,
                modifier = Modifier.fillMaxWidth(),
                onClick = { context.findActivity()?.let { ShareHelper.sendToAi(it, batch.prompt) } },
            )
            TonalButton(
                text = "چسباندن از کلیپ‌بورد",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val clip = ShareHelper.readClipboard(context)
                    if (clip == null) message = "کلیپ‌بورد خالی است." else apply(clip, auto = false)
                },
            )
            AppField(
                value = answer,
                onValueChange = {
                    answer = it
                    val t = it.trim()
                    if (t.endsWith("]") || t.endsWith("}") || t.endsWith("```")) apply(it, auto = true)
                },
                label = "پاسخ هوش مصنوعی (JSON)",
                minLines = 3,
                textStyle = TextStyle(fontSize = 13.sp, textDirection = TextDirection.Ltr),
            )
            TonalButton(
                text = "اعمال پاسخ",
                modifier = Modifier.fillMaxWidth(),
                enabled = answer.isNotBlank(),
                onClick = { apply(answer, auto = false) },
            )
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
