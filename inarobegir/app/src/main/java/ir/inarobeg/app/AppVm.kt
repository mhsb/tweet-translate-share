package ir.inarobeg.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class Screen { Main, History, Chat, Members, Account }

class Snack(val text: String, val label: String? = null, val action: (() -> Unit)? = null)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("inaro", Context.MODE_PRIVATE)

    var booting by mutableStateOf(true)
    var bootError by mutableStateOf<String?>(null)
    var user by mutableStateOf<User?>(null)
    var authBusy by mutableStateOf(false)

    var lists by mutableStateOf<List<ListInfo>>(emptyList())
    var active by mutableStateOf<ListInfo?>(null)
    var items by mutableStateOf<List<Item>>(emptyList())
    var shelves by mutableStateOf<List<Shelf>>(emptyList())
    var members by mutableStateOf<List<Member>>(emptyList())
    var msgs by mutableStateOf<List<Msg>>(emptyList())
    var unread by mutableIntStateOf(0)
    var trips by mutableStateOf<List<Trip>>(emptyList())
    val tripItems = mutableStateMapOf<Long, List<TripItem>>()

    var screen by mutableStateOf(Screen.Main)
    var loading by mutableStateOf(false)
    var snack by mutableStateOf<Snack?>(null)

    private var pendingJoin: String? = null
    private var lastRev = -1L
    private var chatRev = -1L
    private var sinceDel: String? = null
    private var readAt: String? = null
    private var pollJob: Job? = null

    // ---------- helpers ----------
    private fun say(t: String, label: String? = null, action: (() -> Unit)? = null) {
        snack = Snack(t, label, action)
    }

    private fun launchSafe(block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            say(e.message ?: "خطا")
        } catch (e: Exception) {
            say("خطای غیرمنتظره رخ داد.")
        }
    }

    fun memberName(id: String?): String {
        if (id == null) return ""
        if (id == user?.id) return "شما"
        return members.firstOrNull { it.id == id }?.name ?: ""
    }

    private fun patchLocal(id: Long, f: (Item) -> Item) {
        items = items.map { if (it.id == id) f(it) else it }
    }

    private fun nextOrder(): Double = (items.filter { it.inList }.maxOfOrNull { it.sort } ?: 0.0) + 1

    // ---------- session ----------
    private fun boot() {
        viewModelScope.launch {
            booting = true
            bootError = null
            val t = prefs.getString("token", null)
            if (t == null) {
                booting = false
                return@launch
            }
            Api.token = t
            try {
                val u = Api.me()
                if (u == null) clearSession() else {
                    user = u
                    afterLogin()
                }
            } catch (e: ApiException) {
                if (e.code == "network") bootError = e.message else clearSession()
            }
            booting = false
        }
    }

    fun retryBoot() = boot()

    private fun clearSession() {
        prefs.edit().remove("token").apply()
        Api.token = null
        user = null
        lists = emptyList(); active = null; items = emptyList(); shelves = emptyList()
        members = emptyList(); msgs = emptyList(); trips = emptyList(); tripItems.clear()
        unread = 0
        screen = Screen.Main
    }

    private suspend fun afterLogin() {
        loadLists()
        val tok = pendingJoin
        if (tok != null) joinNow(tok)
    }

    private fun finishAuth(r: Pair<User, String>) {
        Api.token = r.second
        prefs.edit().putString("token", r.second).apply()
        user = r.first
    }

    fun signIn(email: String, pass: String) {
        viewModelScope.launch {
            authBusy = true
            try {
                finishAuth(Api.signIn(email.trim(), pass))
                afterLogin()
            } catch (e: ApiException) {
                say(e.message ?: "خطا")
            } finally {
                authBusy = false
            }
        }
    }

    fun signUp(email: String, pass: String, name: String) {
        viewModelScope.launch {
            authBusy = true
            try {
                finishAuth(Api.signUp(email.trim(), pass, name.trim()))
                afterLogin()
                if (lists.isEmpty()) createListNow("لیست خرید")
            } catch (e: ApiException) {
                say(e.message ?: "خطا")
            } finally {
                authBusy = false
            }
        }
    }

    fun forgot(email: String) = launchSafe {
        Api.forgot(email.trim())
        say("اگر این ایمیل ثبت‌نام شده باشد، لینک بازیابی برایش ارسال شد.")
    }

    fun signOut() {
        viewModelScope.launch {
            try { Api.signOut() } catch (e: Exception) { }
            clearSession()
        }
    }

    fun deleteAccount() = launchSafe {
        Api.rpc("delete_my_account")
        clearSession()
    }

    fun updateName(name: String) = launchSafe {
        Api.updateProfile(name.trim(), null)
        user = user?.copy(name = name.trim().ifEmpty { user?.email?.substringBefore('@') ?: "" })
        say("نام ذخیره شد.")
    }

    fun changePassword(pass: String) = launchSafe {
        Api.updateProfile(null, pass)
        say("رمز عبور عوض شد.")
    }

    fun sendFeedback(kind: String, body: String) = launchSafe {
        Api.insert("feedback", listOf(obj("kind" to kind, "body" to body)))
        say("ممنون! پیام شما ارسال شد.")
    }

    // ---------- lists ----------
    private suspend fun loadLists() {
        val arr = Api.select("lists", order = listOf("id" to true))
        val all = (0 until arr.length()).map { parseList(arr.getJSONObject(it)) }
        lists = all
        val wanted = prefs.getLong("active", -1L)
        val pick = all.firstOrNull { it.id == wanted } ?: all.firstOrNull()
        if (pick == null) {
            active = null; items = emptyList(); shelves = emptyList()
        } else {
            openList(pick)
        }
    }

    fun selectList(l: ListInfo) {
        viewModelScope.launch {
            try { openList(l) } catch (e: ApiException) { say(e.message ?: "خطا") }
        }
    }

    private suspend fun openList(l: ListInfo) {
        active = l
        prefs.edit().putLong("active", l.id).apply()
        items = emptyList(); shelves = emptyList(); msgs = emptyList(); members = emptyList()
        trips = emptyList(); tripItems.clear()
        unread = 0
        lastRev = -1L; chatRev = -1L; readAt = null
        sinceDel = nowIso()
        loading = true
        try {
            loadListData(l)
            loadMembersNow(l)
            loadChatNow(l)
        } finally {
            loading = false
        }
    }

    private suspend fun loadListData(l: ListInfo) {
        val (its, shs) = coroutineScope {
            val a = async { Api.select("items", flt(Triple("list_id", "eq", l.id))) }
            val b = async { Api.select("shelves", flt(Triple("list_id", "eq", l.id))) }
            a.await() to b.await()
        }
        if (active?.id != l.id) return
        items = (0 until its.length()).map { parseItem(its.getJSONObject(it)) }
        shelves = (0 until shs.length()).map { parseShelf(shs.getJSONObject(it)) }
    }

    private suspend fun loadMembersNow(l: ListInfo) {
        val r = Api.rpc("list_member_info", obj("lid" to l.id)) as? JSONArray ?: return
        if (active?.id != l.id) return
        members = (0 until r.length()).map { parseMember(r.getJSONObject(it)) }
    }

    fun loadMembers() = launchSafe { active?.let { loadMembersNow(it) } }

    private suspend fun createListNow(name: String) {
        val r = Api.rpc("create_list", obj("list_name" to name.trim())) as? JSONObject ?: return
        val l = parseList(r)
        lists = lists + l
        openList(l)
    }

    fun createList(name: String) = launchSafe {
        createListNow(name)
        screen = Screen.Main
    }

    fun onInvite(token: String) {
        pendingJoin = token
        if (user != null) launchSafe { joinNow(token) }
    }

    private suspend fun joinNow(token: String) {
        pendingJoin = null
        val r = Api.rpc("join_list", obj("invite_token" to token)) as? JSONObject ?: return
        val l = parseList(r)
        if (lists.none { it.id == l.id }) lists = lists + l
        openList(l)
        screen = Screen.Main
        say("به لیست «${l.name}» پیوستید.")
    }

    fun joinWith(text: String) = launchSafe {
        val m = Regex("[a-f0-9]{16,64}").findAll(text.trim().lowercase()).lastOrNull()
        if (m == null) {
            say("کد دعوت‌نامه درست نیست.")
        } else {
            joinNow(m.value)
        }
    }

    fun renameList(name: String) = launchSafe {
        val l = active ?: return@launchSafe
        Api.update("lists", obj("name" to name.trim()), flt(Triple("id", "eq", l.id)))
        val n = l.copy(name = name.trim())
        active = n
        lists = lists.map { if (it.id == n.id) n else it }
    }

    fun leaveList() = launchSafe {
        val l = active ?: return@launchSafe
        val u = user ?: return@launchSafe
        Api.delete("list_members", flt(Triple("list_id", "eq", l.id), Triple("user_id", "eq", u.id)))
        lists = lists.filter { it.id != l.id }
        screen = Screen.Main
        val next = lists.firstOrNull()
        if (next != null) openList(next) else { active = null; items = emptyList() }
    }

    fun deleteList() = launchSafe {
        val l = active ?: return@launchSafe
        Api.delete("lists", flt(Triple("id", "eq", l.id)))
        lists = lists.filter { it.id != l.id }
        screen = Screen.Main
        val next = lists.firstOrNull()
        if (next != null) openList(next) else { active = null; items = emptyList() }
    }

    suspend fun inviteLink(): String? {
        val l = active ?: return null
        return try {
            val tok = Api.rpc("create_invite", obj("lid" to l.id)) as? String
            if (tok == null) null else "https://inarobeg.ir/#join=$tok"
        } catch (e: ApiException) {
            say(e.message ?: "خطا"); null
        }
    }

    // ---------- items ----------
    fun addItem(raw: String) = launchSafe {
        val l = active ?: return@launchSafe
        val n = raw.trim().take(190)
        if (n.isEmpty()) return@launchSafe
        val key = normName(n)
        val ex = items.firstOrNull { normName(it.name) == key }
        if (ex != null) {
            addExistingNow(ex)
            return@launchSafe
        }
        Api.insert(
            "items",
            listOf(
                obj(
                    "list_id" to l.id, "name" to n, "last_price" to 0.0, "quantity" to 1.0,
                    "is_checked" to false, "in_list" to true, "sort_order" to nextOrder(),
                    "shelf" to guessShelf(n, shelves),
                )
            )
        )
        loadListData(l)
    }

    fun addExisting(item: Item) = launchSafe { addExistingNow(item) }

    private suspend fun addExistingNow(item: Item) {
        val l = active ?: return
        if (item.inList) {
            if (item.checked) {
                unbuyNow(item)
                say("«${item.name}» دوباره به حالت نخریده برگشت.")
            } else {
                say("«${item.name}» الان هم در لیست هست.")
            }
            return
        }
        Api.update(
            "items",
            obj("in_list" to true, "is_checked" to false, "quantity" to 1.0, "sort_order" to nextOrder(), "updated_at" to nowIso()),
            flt(Triple("id", "eq", item.id))
        )
        loadListData(l)
    }

    fun buy(item: Item, price: Double) = launchSafe {
        val l = active ?: return@launchSafe
        patchLocal(item.id) { it.copy(price = price, checked = true, checkedBy = user?.id) }
        try {
            Api.update(
                "items",
                obj("last_price" to price, "is_checked" to true, "updated_at" to nowIso()),
                flt(Triple("id", "eq", item.id))
            )
            if (price != item.price || item.price <= 0) {
                Api.insert("price_history", listOf(obj("list_id" to l.id, "item_id" to item.id, "price" to price)))
            }
        } catch (e: Exception) {
            loadListData(l)
            throw e
        }
    }

    fun unbuy(item: Item) = launchSafe { unbuyNow(item) }

    private suspend fun unbuyNow(item: Item) {
        val l = active ?: return
        patchLocal(item.id) { it.copy(checked = false) }
        try {
            Api.update("items", obj("is_checked" to false, "updated_at" to nowIso()), flt(Triple("id", "eq", item.id)))
        } catch (e: Exception) {
            loadListData(l)
            throw e
        }
    }

    fun changeQty(item: Item, delta: Double) = launchSafe {
        val l = active ?: return@launchSafe
        val q = Math.round((item.qty + delta) * 1000) / 1000.0
        if (q <= 0) return@launchSafe
        patchLocal(item.id) { it.copy(qty = q) }
        try {
            Api.update("items", obj("quantity" to q, "updated_at" to nowIso()), flt(Triple("id", "eq", item.id)))
        } catch (e: Exception) {
            loadListData(l)
            throw e
        }
    }

    fun saveItem(item: Item, qty: Double, price: Double, shelf: String?) = launchSafe {
        val l = active ?: return@launchSafe
        val sh = shelf?.trim()?.ifEmpty { null }
        if (sh != null && shelves.none { normName(it.name) == normName(sh) }) {
            Api.insert(
                "shelves",
                listOf(obj("list_id" to l.id, "name" to sh, "sort_order" to ((shelves.maxOfOrNull { it.sort } ?: 0.0) + 1), "hidden" to false))
            )
        }
        val v = obj("quantity" to qty, "shelf" to sh, "updated_at" to nowIso())
        if (price != item.price) v.put("last_price", price)
        Api.update("items", v, flt(Triple("id", "eq", item.id)))
        if (price != item.price && price > 0) {
            Api.insert("price_history", listOf(obj("list_id" to l.id, "item_id" to item.id, "price" to price)))
        }
        loadListData(l)
    }

    fun removeFromList(item: Item) = launchSafe {
        val l = active ?: return@launchSafe
        Api.update(
            "items", obj("in_list" to false, "is_checked" to false, "updated_at" to nowIso()),
            flt(Triple("id", "eq", item.id))
        )
        loadListData(l)
    }

    fun deleteItem(item: Item) = launchSafe {
        val l = active ?: return@launchSafe
        Api.delete("items", flt(Triple("id", "eq", item.id)))
        loadListData(l)
    }

    // ---------- finishing a trip ----------
    fun endShopping() = launchSafe {
        val l = active ?: return@launchSafe
        val inList = items.filter { it.inList }
        val bought = inList.filter { it.checked }
        if (bought.isEmpty()) return@launchSafe
        val spent = bought.sumOf { it.price * it.qty }
        val s = Api.insert(
            "sessions",
            listOf(obj("list_id" to l.id, "total_spent" to spent, "bought_count" to bought.size, "skipped_count" to inList.size - bought.size))
        )
        val sid = s.getJSONObject(0).getLong("id")
        try {
            Api.insert(
                "session_items",
                inList.map {
                    obj(
                        "list_id" to l.id, "session_id" to sid, "item_id" to it.id, "name" to it.name,
                        "shelf" to it.shelf, "quantity" to it.qty, "unit_price" to it.price, "bought" to it.checked,
                    )
                }
            )
            Api.update(
                "items", obj("in_list" to false, "is_checked" to false, "updated_at" to nowIso()),
                flt(Triple("list_id", "eq", l.id), Triple("in_list", "eq", true))
            )
        } catch (e: Exception) {
            try { Api.delete("sessions", flt(Triple("id", "eq", sid))) } catch (_: Exception) { }
            throw e
        }
        loadListData(l)
        trips = emptyList()
        say("خرید ثبت شد.", "بازگردانی") { undoEnd(sid) }
    }

    private fun undoEnd(sid: Long) = launchSafe {
        val l = active ?: return@launchSafe
        val rows = Api.select("session_items", flt(Triple("session_id", "eq", sid)))
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            if (r.isNull("item_id")) continue
            Api.update(
                "items",
                obj("in_list" to true, "is_checked" to r.b("bought"), "quantity" to r.d("quantity", 1.0), "updated_at" to nowIso()),
                flt(Triple("id", "eq", r.getLong("item_id")))
            )
        }
        Api.delete("sessions", flt(Triple("id", "eq", sid)))
        trips = emptyList()
        loadListData(l)
        say("خرید بازگردانده شد.")
    }

    // ---------- history ----------
    fun loadTrips() = launchSafe {
        val l = active ?: return@launchSafe
        val a = Api.select("sessions", flt(Triple("list_id", "eq", l.id)), order = listOf("ended_at" to false), limit = 60)
        trips = (0 until a.length()).map { parseTrip(a.getJSONObject(it)) }
    }

    fun loadTripItems(id: Long) = launchSafe {
        if (tripItems.containsKey(id)) return@launchSafe
        val a = Api.select("session_items", flt(Triple("session_id", "eq", id)))
        tripItems[id] = (0 until a.length()).map { parseTripItem(a.getJSONObject(it)) }
    }

    fun buyAgain(id: Long) = launchSafe {
        val l = active ?: return@launchSafe
        val rows = tripItems[id] ?: run {
            val a = Api.select("session_items", flt(Triple("session_id", "eq", id)))
            (0 until a.length()).map { parseTripItem(a.getJSONObject(it)) }
        }
        var order = nextOrder()
        var n = 0
        for (r in rows) {
            val itemId = r.itemId ?: continue
            Api.update(
                "items",
                obj("in_list" to true, "is_checked" to false, "quantity" to r.qty, "sort_order" to order, "updated_at" to nowIso()),
                flt(Triple("id", "eq", itemId))
            )
            order += 1
            n++
        }
        loadListData(l)
        screen = Screen.Main
        say(if (n > 0) "${faDigits(n.toString())} کالا دوباره به لیست آمد." else "کالایی برای برگرداندن پیدا نشد.")
    }

    // ---------- chat ----------
    private suspend fun loadChatNow(l: ListInfo) {
        val a = Api.select("list_messages", flt(Triple("list_id", "eq", l.id)), order = listOf("id" to false), limit = 100)
        val m = (0 until a.length()).map { parseMsg(a.getJSONObject(it)) }.reversed()
        val u = user ?: return
        val mem = Api.select("list_members", flt(Triple("list_id", "eq", l.id), Triple("user_id", "eq", u.id)))
        if (active?.id != l.id) return
        readAt = if (mem.length() > 0) mem.getJSONObject(0).s("chat_read_at") else null
        msgs = m
        recountUnread()
    }

    private fun recountUnread() {
        val me = user?.id
        val r = readAt
        unread = msgs.count { it.userId != me && (r == null || it.at > r) }
    }

    fun openChat() {
        screen = Screen.Chat
        markRead()
    }

    fun markRead() {
        val l = active ?: return
        if (unread == 0 && msgs.isEmpty()) return
        readAt = nowIso()
        unread = 0
        viewModelScope.launch {
            try { Api.rpc("mark_chat_read", obj("lid" to l.id)) } catch (e: Exception) { }
        }
    }

    fun sendMsg(text: String) = launchSafe {
        val l = active ?: return@launchSafe
        val t = text.trim()
        if (t.isEmpty()) return@launchSafe
        val r = Api.insert("list_messages", listOf(obj("list_id" to l.id, "body" to t.take(1000))))
        if (r.length() > 0) {
            val m = parseMsg(r.getJSONObject(0))
            if (msgs.none { it.id == m.id }) msgs = msgs + m
        }
        markRead()
    }

    fun deleteMsg(id: Long) = launchSafe {
        Api.delete("list_messages", flt(Triple("id", "eq", id)))
        msgs = msgs.filter { it.id != id }
    }

    // ---------- polling (replaces realtime) ----------
    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                pollOnce()
                delay(4000)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun pollOnce() {
        val l = active ?: return
        if (user == null) return
        try {
            val o = Api.poll(l.id, chatRev, msgs.maxOfOrNull { it.id } ?: 0L, sinceDel)
            if (active?.id != l.id) return
            val rev = o.optLong("rev")
            if (rev != lastRev) {
                lastRev = rev
                loadListData(l)
            }
            val cr = o.optLong("chat_rev")
            if (cr != chatRev) {
                chatRev = cr
                val add = o.optJSONArray("messages")
                var list = msgs
                if (add != null) {
                    for (i in 0 until add.length()) {
                        val m = parseMsg(add.getJSONObject(i))
                        if (list.none { it.id == m.id }) list = list + m
                    }
                }
                val del = o.optJSONArray("deleted")
                if (del != null && del.length() > 0) {
                    val ids = (0 until del.length()).map { del.getLong(it) }.toSet()
                    list = list.filter { it.id !in ids }
                }
                msgs = list
                if (!o.isNull("now") && o.has("now")) sinceDel = o.getString("now")
                if (screen == Screen.Chat) markRead() else recountUnread()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // short network hiccups are silent
        }
    }

    fun refreshNow() {
        viewModelScope.launch { pollOnce() }
    }

    init {
        boot()
    }
}
