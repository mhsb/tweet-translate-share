package ir.inarobeg.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Paper mode: write the list line by line, like on a notepad. */
@Composable
fun PaperDialog(vm: AppVm) {
    val dark = isSystemInDarkTheme()
    val paper = if (dark) Color(0xFF25231D) else Color(0xFFFFF8E6)
    val rule = if (dark) Color(0xFF3B382D) else Color(0xFFE6DCB9)
    val ink = if (dark) Color(0xFFEDE7D3) else Color(0xFF2B2A33)
    val margin = Color(0xFFE57373)

    var text by remember { mutableStateOf("") }
    var qtyOn by remember { mutableStateOf(false) }
    var qty by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Long?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val pending = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()

    val lines = vm.items.filter { it.inList && !it.checked }.sortedWith(compareBy<Item>({ it.sort }, { it.name }))
    val have = lines.map { normName(it.name) }.toSet()
    val pend = pending.filter { normName(it) !in have }
    val total = lines.size + pend.size

    fun commit(raw: String, q: Double?) {
        val t = raw.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return
        var name = t
        var n = 1.0
        splitQty(t)?.let { name = it.first; n = it.second }
        if (q != null && q > 0) n = q
        val ex = vm.items.firstOrNull { normName(it.name) == normName(name) }
        if (ex != null && ex.inList && !ex.checked) {
            note = "«${ex.name}» از قبل در لیست است."
            scope.launch { delay(2800); note = null }
            return
        }
        val shown = ex?.name ?: name
        pending.add(shown)
        scope.launch { delay(10000); pending.remove(shown) }
        vm.addItem(name, n)
    }

    fun submit() {
        if (text.isBlank()) {
            if (qtyOn) { qtyOn = false; qty = "" }
            return
        }
        commit(text, if (qtyOn) parseNum(qty) else null)
        text = ""; qty = ""; qtyOn = false
    }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(total) { scroll.animateScrollTo(scroll.maxValue) }

    Dialog(onDismissRequest = { vm.showPaper = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(paper).statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("حالت کاغذی", color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(
                        if (total > 0) "${faDigits(total.toString())} کالا" else "هر خط یک کالا؛ «شیر ۲» یعنی دو تا شیر.",
                        color = ink.copy(alpha = 0.6f), fontSize = 12.sp,
                    )
                }
                TextButton(onClick = {
                    if (text.isNotBlank()) submit()
                    vm.showPaper = false
                }) { Text("تمام", fontWeight = FontWeight.Bold) }
            }
            note?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = Color(0xFFB45309), fontSize = 13.sp) }
            Box(Modifier.weight(1f).fillMaxWidth().drawBehind {
                val x = size.width - 46.dp.toPx()
                drawLine(margin.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    lines.forEachIndexed { i, it ->
                        val open = editing == it.id
                        PaperRow(i + 1, rule, ink, onClick = { editing = if (open) null else it.id }) {
                            Text(it.name, Modifier.weight(1f), color = ink, fontSize = 18.sp)
                            if (it.qty != 1.0) Text("× ${fmtNum(it.qty)}", color = ink.copy(alpha = 0.7f), fontSize = 15.sp)
                            if (it.price > 0) {
                                Spacer(Modifier.width(10.dp))
                                Text(fmtNum(it.price), color = ink.copy(alpha = 0.5f), fontSize = 13.sp)
                            }
                        }
                        if (open) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 46.dp, end = 8.dp).drawBehind {
                                    drawLine(rule, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx())
                                },
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(onClick = { vm.changeQty(it, -1.0) }) { Text("−", fontSize = 20.sp) }
                                Text(fmtNum(it.qty), color = ink, fontWeight = FontWeight.Bold)
                                TextButton(onClick = { vm.changeQty(it, 1.0) }) { Text("+", fontSize = 20.sp) }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { editing = null; vm.removeFromList(it) }) {
                                    Icon(Icons.Filled.Delete, "حذف از لیست", tint = Color(0xFFD64545))
                                }
                                TextButton(onClick = { editing = null }) { Text("باشه") }
                            }
                        }
                    }
                    pend.forEachIndexed { i, name ->
                        PaperRow(lines.size + i + 1, rule, ink, onClick = {}) {
                            Text(name, Modifier.weight(1f), color = ink.copy(alpha = 0.5f), fontSize = 18.sp)
                        }
                    }
                    PaperRow(total + 1, rule, ink, onClick = {}) {
                        BasicTextField(
                            value = text, onValueChange = { text = it },
                            modifier = Modifier.weight(1f).focusRequester(focus),
                            singleLine = true,
                            textStyle = TextStyle(color = ink, fontSize = 18.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { submit() }),
                            decorationBox = { inner ->
                                if (text.isEmpty()) Text("بنویسید…", color = ink.copy(alpha = 0.35f), fontSize = 18.sp)
                                inner()
                            },
                        )
                        if (qtyOn) {
                            BasicTextField(
                                value = qty, onValueChange = { qty = it },
                                modifier = Modifier.width(56.dp),
                                singleLine = true,
                                textStyle = TextStyle(color = ink, fontSize = 18.sp, textAlign = TextAlign.Center),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = { submit() }),
                                decorationBox = { inner ->
                                    if (qty.isEmpty()) Text("تعداد", color = ink.copy(alpha = 0.35f), fontSize = 14.sp)
                                    inner()
                                },
                            )
                        }
                    }
                }
            }
            val sp = splitQty(text)
            val key = normName(sp?.first ?: text)
            val chips = if (key.isNotEmpty()) {
                vm.items.filter { !(it.inList && !it.checked) && normName(it.name).contains(key) }.take(10)
            } else {
                vm.items.filter { !it.inList }.sortedWith(compareByDescending<Item> { vm.freq(it) }.thenBy { it.name }).take(10)
            }
            if (chips.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chips.forEach { c -> SuggestionChip(onClick = { commit(c.name, null); text = "" }, label = { Text(c.name) }) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { qtyOn = !qtyOn; if (!qtyOn) qty = "" }) { Text(if (qtyOn) "بدون تعداد" else "× تعداد") }
                Spacer(Modifier.weight(1f))
                if (sp != null) Text("× ${fmtNum(sp.second)}", color = ink.copy(alpha = 0.6f), modifier = Modifier.padding(end = 10.dp))
                GradientButton("بعدی ✓", onClick = { submit() }, modifier = Modifier.width(120.dp))
            }
        }
    }
}

@Composable
private fun PaperRow(no: Int, rule: Color, ink: Color, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .drawBehind { drawLine(rule, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx()) }
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(faDigits(no.toString()), Modifier.width(46.dp), textAlign = TextAlign.Center, color = ink.copy(alpha = 0.4f), fontSize = 14.sp)
        Row(Modifier.weight(1f).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}
