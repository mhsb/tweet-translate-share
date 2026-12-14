package ir.inarobeg.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: AppVm) {
    val l = vm.active
    var listMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var newList by remember { mutableStateOf(false) }
    var join by remember { mutableStateOf(false) }
    var showEnd by remember { mutableStateOf(false) }
    var showShelves by remember { mutableStateOf(false) }
    var showBought by remember { mutableStateOf(true) }
    var priceFor by remember { mutableStateOf<Item?>(null) }
    var editing by remember { mutableStateOf<Item?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = NoInsets,
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp)).clickable { listMenu = true }.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(l?.name ?: "ایناروبگیر", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Filled.KeyboardArrowDown, null)
                        }
                        DropdownMenu(expanded = listMenu, onDismissRequest = { listMenu = false }) {
                            vm.lists.forEach { li ->
                                DropdownMenuItem(
                                    text = { Text(li.name) },
                                    onClick = { listMenu = false; vm.selectList(li) },
                                    leadingIcon = if (li.id == l?.id) ({ Icon(Icons.Filled.Check, null) }) else null,
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("لیست جدید") }, onClick = { listMenu = false; newList = true })
                            DropdownMenuItem(text = { Text("پیوستن با دعوت‌نامه") }, onClick = { listMenu = false; join = true })
                        }
                    }
                },
                actions = {
                    if (l != null) {
                        IconButton(onClick = { vm.screen = Screen.Members; vm.loadMembers() }) { Icon(Icons.Filled.Person, "اعضا و دعوت") }
                    }
                    Box {
                        IconButton(onClick = { moreMenu = true }) { Icon(Icons.Filled.MoreVert, "بیشتر") }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            if (l != null) {
                                DropdownMenuItem(text = { Text("مدیریت قفسه‌ها") }, onClick = { moreMenu = false; showShelves = true })
                                DropdownMenuItem(
                                    text = { Text("گروه‌بندی بر اساس قفسه") },
                                    onClick = { moreMenu = false; vm.toggleGroup() },
                                    leadingIcon = if (vm.groupByShelf) ({ Icon(Icons.Filled.Check, null) }) else null,
                                )
                            }
                            DropdownMenuItem(text = { Text("حساب من") }, onClick = { moreMenu = false; vm.screen = Screen.Account })
                        }
                    }
                },
            )
        },
        bottomBar = { if (l != null) AddBar(vm) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            AnimatedVisibility(visible = vm.offline) {
                Text(
                    "آفلاین هستید؛ آخرین اطلاعات ذخیره‌شده را می‌بینید.",
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)).padding(8.dp),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                )
            }
            if (l == null) {
                EmptyLists(onNew = { newList = true }, onJoin = { join = true })
            } else {
                val inList = remember(vm.items) { vm.items.filter { it.inList } }
                val toBuy = remember(inList) { inList.filter { !it.checked } }
                val bought = remember(inList) { inList.filter { it.checked }.sortedBy { it.name } }
                val groups = remember(toBuy, vm.shelves, vm.groupByShelf) {
                    if (vm.groupByShelf) groupItems(toBuy, vm.shelves)
                    else if (toBuy.isEmpty()) emptyList()
                    else listOf("" to toBuy.sortedWith(compareBy<Item>({ it.sort }, { it.name })))
                }
                if (inList.isNotEmpty()) Summary(inList)
                if (inList.isEmpty() && !vm.loading) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Filled.ShoppingCart, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                        Spacer(Modifier.height(12.dp))
                        Text("لیست خالی است", style = MaterialTheme.typography.titleMedium)
                        Text("اسم کالا را پایین بنویسید و + بزنید.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                } else {
                    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refreshManual() }, modifier = Modifier.weight(1f)) {
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                            groups.forEach { (shelf, its) ->
                                if (shelf.isNotEmpty()) {
                                    item(key = "h:$shelf") { SectionHeader(shelf) }
                                }
                                items(its, key = { it.id }) { x ->
                                    Row2(vm, x, onPrice = { priceFor = it }, onOpen = { editing = it })
                                }
                            }
                            if (bought.isNotEmpty()) {
                                item(key = "h:bought") {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { showBought = !showBought }.padding(start = 16.dp, end = 12.dp, top = 18.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "خریداری شده (${faDigits(bought.size.toString())})",
                                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.weight(1f),
                                        )
                                        Icon(if (showBought) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
                                    }
                                }
                                if (showBought) {
                                    items(bought, key = { it.id }) { x ->
                                        Row2(vm, x, onPrice = { priceFor = it }, onOpen = { editing = it })
                                    }
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(visible = bought.isNotEmpty()) {
                    androidx.compose.material3.Button(
                        onClick = { showEnd = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(50.dp),
                    ) { Text("پایان خرید", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    if (newList) PromptDialog("لیست جدید", "نام لیست", "بساز", onConfirm = { newList = false; vm.createList(it) }, onDismiss = { newList = false })
    if (join) PromptDialog(
        "پیوستن به لیست", "لینک یا کد دعوت", "بپیوند",
        hint = "لینکی که صاحب لیست فرستاده را اینجا بچسبانید.",
        onConfirm = { join = false; vm.joinWith(it) }, onDismiss = { join = false },
    )
    priceFor?.let { it ->
        PriceDialog(it.name, onConfirm = { p -> priceFor = null; vm.buy(it, p) }, onDismiss = { priceFor = null })
    }
    editing?.let { it -> EditItemDialog(vm, it, onDismiss = { editing = null }) }
    if (showShelves) ShelvesDialog(vm, onDismiss = { showShelves = false })
    if (showEnd) {
        val inList = vm.items.filter { it.inList }
        val got = inList.filter { it.checked }
        ConfirmDialog(
            title = "پایان خرید؟",
            text = "خریداری‌شده: ${faDigits(got.size.toString())} کالا\n" +
                "هزینه: ${money(got.sumOf { it.price * it.qty })}\n" +
                "نخریده‌ها: ${faDigits((inList.size - got.size).toString())} کالا (در تاریخچه می‌ماند)",
            confirm = "ثبت خرید",
            onConfirm = { showEnd = false; vm.endShopping() },
            onDismiss = { showEnd = false },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
    )
}

@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.Row2(vm: AppVm, x: Item, onPrice: (Item) -> Unit, onOpen: (Item) -> Unit) {
    ItemRow(
        item = x,
        who = if (x.checked && x.checkedBy != vm.user?.id) vm.memberName(x.checkedBy) else "",
        trend = vm.trendOf(x),
        onTick = {
            if (x.checked) vm.unbuy(x)
            else if (x.price > 0) vm.buy(x, x.price)
            else onPrice(x)
        },
        onMinus = { vm.changeQty(x, -1.0) },
        onPlus = { vm.changeQty(x, 1.0) },
        onOpen = { onOpen(x) },
        modifier = Modifier.animateItem(),
    )
}

@Composable
private fun EmptyLists(onNew: () -> Unit, onJoin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.ShoppingCart, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        Spacer(Modifier.height(12.dp))
        Text("هنوز لیستی ندارید", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onNew) { Text("ساخت لیست جدید") }
        TextButton(onClick = onJoin) { Text("پیوستن با لینک دعوت") }
    }
}

@Composable
private fun Summary(inList: List<Item>) {
    val done = inList.count { it.checked }
    val total = inList.sumOf { it.price * it.qty }
    val spent = inList.filter { it.checked }.sumOf { it.price * it.qty }
    val target = if (inList.isEmpty()) 0f else done.toFloat() / inList.size
    val progress by animateFloatAsState(target, label = "progress")
    Card(
        Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${faDigits(done.toString())} از ${faDigits(inList.size.toString())} خریداری شد",
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (total > 0) Text(money(total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
            )
            if (spent > 0) {
                Spacer(Modifier.height(6.dp))
                Text("خرج‌شده تا الان: ${money(spent)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun TrendText(t: PriceTrend) {
    val col = if (t.up) Color(0xFFD64545) else Color(0xFF2E9E5B)
    Text(
        (if (t.up) "▲" else "▼") + if (t.pct > 0) " ${faDigits(t.pct.toString())}٪" else "",
        color = col, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun ItemRow(
    item: Item, who: String, trend: PriceTrend?,
    onTick: () -> Unit, onMinus: () -> Unit, onPlus: () -> Unit, onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fill by animateColorAsState(
        if (item.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, label = "fill",
    )
    val tickAlpha by animateFloatAsState(if (item.checked) 1f else 0f, label = "tick")
    val textColor by animateColorAsState(
        if (item.checked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else MaterialTheme.colorScheme.onSurface, label = "txt",
    )
    Row(
        modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clickable(onClick = onTick), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(fill)
                    .border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check, null, Modifier.size(16.dp).alpha(tickAlpha),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name, color = textColor, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.price > 0) Text(money(item.price * item.qty), style = MaterialTheme.typography.bodySmall, color = textColor)
                if (trend != null && !item.checked) TrendText(trend)
                if (who.isNotEmpty()) Text("خرید: $who", style = MaterialTheme.typography.bodySmall, color = textColor)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundBtn("−", onMinus)
            Text(fmtNum(item.qty), modifier = Modifier.width(34.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            RoundBtn("+", onPlus)
        }
    }
}

@Composable
private fun RoundBtn(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun AddBar(vm: AppVm) {
    var text by remember { mutableStateOf("") }
    val sugg = remember(text, vm.items) {
        if (text.isBlank()) emptyList()
        else {
            val k = normName(text)
            vm.items.filter { !it.inList && normName(it.name).contains(k) }.take(8)
        }
    }
    fun submit() {
        if (text.isNotBlank()) {
            vm.addItem(text)
            text = ""
        }
    }
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (sugg.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sugg.forEach { s ->
                        SuggestionChip(onClick = { vm.addExisting(s); text = "" }, label = { Text(s.name) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("چه چیزی لازم دارید؟") },
                    singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { submit() }, modifier = Modifier.size(52.dp)) { Icon(Icons.Filled.Add, "افزودن") }
            }
        }
    }
}

@Composable
private fun EditItemDialog(vm: AppVm, item: Item, onDismiss: () -> Unit) {
    var qty by remember { mutableStateOf(plainNum(item.qty)) }
    var price by remember { mutableStateOf(if (item.price > 0) plainNum(item.price) else "") }
    var shelf by remember { mutableStateOf(item.shelf?.trim().orEmpty()) }
    var menu by remember { mutableStateOf(false) }
    var newShelf by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val q = parseNum(qty)
    val p = if (price.isBlank()) 0.0 else parseNum(price)
    val ok = q != null && q > 0 && p != null && p >= 0
    val hist = vm.priceHist[item.id].orEmpty()

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    qty, { qty = it }, label = { Text("تعداد / مقدار") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    price, { price = it }, label = { Text("قیمت واحد (تومان)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (newShelf) {
                    OutlinedTextField(shelf, { shelf = it }, label = { Text("نام قفسه‌ی جدید") }, singleLine = true)
                } else {
                    Box {
                        OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (shelf.isEmpty()) "قفسه: بدون قفسه" else "قفسه: $shelf", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("بدون قفسه") }, onClick = { shelf = ""; menu = false })
                            vm.shelves.filter { !it.hidden }.sortedWith(compareBy<Shelf>({ it.sort }, { it.name })).forEach { s ->
                                DropdownMenuItem(text = { Text(s.name) }, onClick = { shelf = s.name; menu = false })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("قفسه‌ی جدید…") }, onClick = { newShelf = true; shelf = ""; menu = false })
                        }
                    }
                }
                if (hist.isNotEmpty()) {
                    HorizontalDivider()
                    Text("تاریخچه‌ی قیمت", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    for (i in hist.size - 1 downTo maxOf(0, hist.size - 5)) {
                        val h = hist[i]
                        val prev = if (i > 0) hist[i - 1].price else null
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtDay(h.at), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            if (prev != null && prev != h.price) {
                                val pct = if (prev > 0) Math.round(Math.abs(h.price - prev) / prev * 100).toInt() else 0
                                TrendText(PriceTrend(h.price > prev, pct))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(money(h.price), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { vm.removeFromList(item); onDismiss() }) { Text("حذف از لیست") }
                    TextButton(onClick = { confirmDelete = true }) { Text("حذف همیشگی", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ok,
                onClick = { vm.saveItem(item, q ?: item.qty, p ?: 0.0, shelf); onDismiss() },
            ) { Text("ذخیره") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    )
    if (confirmDelete) {
        ConfirmDialog(
            "حذف همیشگی", "«${item.name}» و قیمت‌هایش از فهرست کالاها پاک می‌شود. مطمئنید؟", "حذف",
            onConfirm = { confirmDelete = false; vm.deleteItem(item); onDismiss() },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun ShelvesDialog(vm: AppVm, onDismiss: () -> Unit) {
    var newName by remember { mutableStateOf("") }
    var rename by remember { mutableStateOf<Shelf?>(null) }
    var del by remember { mutableStateOf<Shelf?>(null) }
    val sorted = vm.shelves.sortedWith(compareBy<Shelf>({ it.sort }, { it.name }))
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("مدیریت قفسه‌ها", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text("بستن") }
                }
                Text(
                    "ترتیب این فهرست همان ترتیب قفسه‌ها در لیست است. قفسه‌ی پنهان در منوی انتخاب نمی‌آید.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        newName, { newName = it }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("نام قفسه‌ی جدید") },
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(onClick = { if (newName.isNotBlank()) { vm.addShelf(newName); newName = "" } }) {
                        Icon(Icons.Filled.Add, "افزودن")
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false).padding(top = 8.dp)) {
                    items(sorted, key = { it.id }) { s ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(
                                s.name + if (s.hidden) "  (پنهان)" else "",
                                fontWeight = FontWeight.Bold,
                                color = if (s.hidden) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurface,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.moveShelf(s, -1) }) { Icon(Icons.Filled.KeyboardArrowUp, "بالا") }
                                IconButton(onClick = { vm.moveShelf(s, 1) }) { Icon(Icons.Filled.KeyboardArrowDown, "پایین") }
                                IconButton(onClick = { rename = s }) { Icon(Icons.Filled.Edit, "تغییر نام") }
                                TextButton(onClick = { vm.toggleShelfHidden(s) }) { Text(if (s.hidden) "نمایش" else "پنهان") }
                                IconButton(onClick = { del = s }) { Icon(Icons.Filled.Delete, "حذف", tint = MaterialTheme.colorScheme.error) }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
    rename?.let { s ->
        PromptDialog("تغییر نام قفسه", "نام جدید", "ذخیره", initial = s.name, onConfirm = { rename = null; vm.renameShelf(s, it) }, onDismiss = { rename = null })
    }
    del?.let { s ->
        ConfirmDialog(
            "حذف قفسه", "قفسه‌ی «${s.name}» پاک می‌شود و کالاهایش «بدون قفسه» می‌شوند.", "حذف",
            { del = null; vm.deleteShelf(s) }, { del = null },
        )
    }
}
