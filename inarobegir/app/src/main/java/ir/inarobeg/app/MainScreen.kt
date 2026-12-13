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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: AppVm) {
    val l = vm.active
    var listMenu by remember { mutableStateOf(false) }
    var newList by remember { mutableStateOf(false) }
    var join by remember { mutableStateOf(false) }
    var showEnd by remember { mutableStateOf(false) }
    var priceFor by remember { mutableStateOf<Item?>(null) }
    var editing by remember { mutableStateOf<Item?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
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
                        IconButton(onClick = { vm.openChat() }) {
                            BadgedBox(badge = { if (vm.unread > 0) Badge { Text(faDigits(vm.unread.toString())) } }) {
                                Icon(Icons.Filled.Email, "گفتگو")
                            }
                        }
                        IconButton(onClick = { vm.screen = Screen.History; vm.loadTrips() }) { Icon(Icons.Filled.DateRange, "تاریخچه") }
                        IconButton(onClick = { vm.screen = Screen.Members; vm.loadMembers() }) { Icon(Icons.Filled.Person, "اعضا") }
                    }
                    IconButton(onClick = { vm.screen = Screen.Account }) { Icon(Icons.Filled.Settings, "حساب") }
                },
            )
        },
        bottomBar = { if (l != null) AddBar(vm) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (l == null) {
                EmptyLists(onNew = { newList = true }, onJoin = { join = true })
            } else {
                val inList = vm.items.filter { it.inList }
                val groups = remember(vm.items, vm.shelves) { groupItems(inList, vm.shelves) }
                Column(Modifier.fillMaxSize()) {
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
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                            groups.forEach { (shelf, its) ->
                                item(key = "h:$shelf") {
                                    Text(
                                        shelf, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
                                    )
                                }
                                items(its, key = { it.id }) { it ->
                                    ItemRow(
                                        item = it,
                                        who = if (it.checked && it.checkedBy != vm.user?.id) vm.memberName(it.checkedBy) else "",
                                        onTick = {
                                            if (it.checked) vm.unbuy(it)
                                            else if (it.price > 0) vm.buy(it, it.price)
                                            else priceFor = it
                                        },
                                        onMinus = { vm.changeQty(it, -1.0) },
                                        onPlus = { vm.changeQty(it, 1.0) },
                                        onOpen = { editing = it },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                        }
                    }
                    AnimatedVisibility(visible = inList.any { it.checked }) {
                        Button(
                            onClick = { showEnd = true },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(50.dp),
                        ) { Text("پایان خرید", fontWeight = FontWeight.Bold) }
                    }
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
    editing?.let { it ->
        EditItemDialog(vm, it, onDismiss = { editing = null })
    }
    if (showEnd) {
        val inList = vm.items.filter { it.inList }
        val bought = inList.filter { it.checked }
        AlertDialog2(
            title = "پایان خرید؟",
            text = "خریداری‌شده: ${faDigits(bought.size.toString())} کالا\n" +
                "هزینه: ${money(bought.sumOf { it.price * it.qty })}\n" +
                "نخریده‌ها: ${faDigits((inList.size - bought.size).toString())} کالا (در تاریخچه می‌ماند)",
            confirm = "ثبت خرید",
            onConfirm = { showEnd = false; vm.endShopping() },
            onDismiss = { showEnd = false },
        )
    }
}

@Composable
private fun AlertDialog2(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    ConfirmDialog(title, text, confirm, onConfirm, onDismiss)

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
        Button(onClick = onNew) { Text("ساخت لیست جدید") }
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
private fun ItemRow(
    item: Item, who: String,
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
            val sub = buildList {
                if (item.price > 0) add(money(item.price * item.qty))
                if (who.isNotEmpty()) add("خرید: $who")
            }.joinToString("  ·  ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = textColor)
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
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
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

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
