package ir.inarobeg.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(message: String, val code: String = "") : Exception(message)

typealias Flt = Triple<String, String, Any?>

fun flt(vararg f: Flt): JSONArray {
    val a = JSONArray()
    for (x in f) a.put(JSONArray().put(x.first).put(x.second).put(x.third ?: JSONObject.NULL))
    return a
}

fun obj(vararg p: Pair<String, Any?>): JSONObject {
    val o = JSONObject()
    for (x in p) o.put(x.first, x.second ?: JSONObject.NULL)
    return o
}

private fun faError(msg: String, code: String): String {
    val m = msg.lowercase()
    return when {
        "invalid login" in m -> "ایمیل یا رمز عبور درست نیست."
        "already registered" in m -> "با این ایمیل قبلاً ثبت‌نام شده است."
        "validate email" in m -> "قالب ایمیل درست نیست."
        "at least 6" in m -> "رمز عبور باید حداقل ۶ نویسه باشد."
        "too many" in m -> "درخواست‌ها زیاد بود؛ کمی بعد دوباره تلاش کنید."
        "signups are closed" in m -> "ثبت‌نام فعلاً بسته است."
        "disabled" in m -> "این حساب غیرفعال شده است."
        "reset link" in m -> "این لینک بازیابی نامعتبر است یا منقضی شده."
        "invalid or expired invite" in m -> "دعوت‌نامه نامعتبر است یا منقضی شده."
        "list is full" in m -> "ظرفیت این لیست پر است."
        "only the owner" in m -> "فقط سازنده‌ی لیست می‌تواند این کار را بکند."
        "not signed in" in m -> "نشست شما تمام شده؛ دوباره وارد شوید."
        "not a member" in m || "permission denied" in m -> "اجازه‌ی این کار را ندارید."
        "duplicate" in m -> "این مورد قبلاً وجود دارد."
        else -> msg
    }
}

object Api {
    @Volatile
    var token: String? = null

    suspend fun post(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        token?.let { body.put("t", it) }
        val conn = URL(BuildConfig.API_URL).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 25000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("پاسخ نامعتبر از سرور ($code)", "bad_response")
            }
            val err = json.optJSONObject("error")
            if (err != null) {
                val c = if (err.isNull("code")) "" else err.optString("code")
                throw ApiException(faError(err.optString("message"), c), c)
            }
            json
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException("اتصال به سرور برقرار نشد. اینترنت را بررسی کنید.", "network")
        } finally {
            conn.disconnect()
        }
    }

    // ---- auth ----
    private fun parseAuth(d: JSONObject): Pair<User, String> =
        parseUser(d.getJSONObject("user")) to d.getString("access_token")

    suspend fun signIn(email: String, pass: String): Pair<User, String> =
        parseAuth(post(obj("a" to "auth", "op" to "signIn", "email" to email, "password" to pass)).getJSONObject("data"))

    suspend fun signUp(email: String, pass: String, name: String): Pair<User, String> =
        parseAuth(post(obj("a" to "auth", "op" to "signUp", "email" to email, "password" to pass, "display_name" to name)).getJSONObject("data"))

    suspend fun me(): User? {
        val d = post(obj("a" to "auth", "op" to "me")).getJSONObject("data")
        return if (d.isNull("user")) null else parseUser(d.getJSONObject("user"))
    }

    suspend fun signOut() {
        post(obj("a" to "auth", "op" to "signOut"))
    }

    suspend fun forgot(email: String) {
        post(obj("a" to "auth", "op" to "forgot", "email" to email))
    }

    suspend fun recover(token: String, password: String): Pair<User, String> =
        parseAuth(post(obj("a" to "auth", "op" to "recover", "token" to token, "password" to password)).getJSONObject("data"))

    suspend fun updateProfile(name: String?, password: String?) {
        val b = obj("a" to "auth", "op" to "update")
        if (name != null) b.put("display_name", name)
        if (password != null) b.put("password", password)
        post(b)
    }

    // ---- tables ----
    private suspend fun q(table: String, op: String, fill: JSONObject.() -> Unit): JSONObject {
        val b = obj("a" to "q", "table" to table, "op" to op)
        b.fill()
        return post(b)
    }

    suspend fun select(
        table: String,
        filters: JSONArray = JSONArray(),
        order: List<Pair<String, Boolean>> = emptyList(),
        limit: Int? = null,
        columns: String = "*",
        range: Pair<Int, Int>? = null,
    ): JSONArray {
        val r = q(table, "select") {
            put("columns", columns)
            put("filters", filters)
            if (order.isNotEmpty()) {
                val o = JSONArray()
                for (x in order) o.put(JSONArray().put(x.first).put(x.second))
                put("order", o)
            }
            if (limit != null) put("limit", limit)
            if (range != null) put("range", JSONArray().put(range.first).put(range.second))
        }
        return r.optJSONArray("data") ?: JSONArray()
    }

    /** Reads every row (the server returns at most 1000 per call). */
    suspend fun selectAll(
        table: String,
        filters: JSONArray = JSONArray(),
        columns: String = "*",
        order: List<Pair<String, Boolean>> = emptyList(),
    ): JSONArray {
        val out = JSONArray()
        var from = 0
        while (from < 30000) {
            val d = select(table, filters, order, null, columns, from to (from + 999))
            for (i in 0 until d.length()) out.put(d.get(i))
            if (d.length() < 1000) break
            from += 1000
        }
        return out
    }

    suspend fun insert(table: String, rows: List<JSONObject>): JSONArray {
        val out = JSONArray()
        for (chunk in rows.chunked(200)) {
            val arr = JSONArray()
            for (x in chunk) arr.put(x)
            val r = q(table, "insert") { put("rows", arr) }
            val d = r.optJSONArray("data")
            if (d != null) for (i in 0 until d.length()) out.put(d.get(i))
        }
        return out
    }

    suspend fun update(table: String, values: JSONObject, filters: JSONArray) {
        q(table, "update") { put("values", values); put("filters", filters) }
    }

    suspend fun delete(table: String, filters: JSONArray) {
        q(table, "delete") { put("filters", filters) }
    }

    suspend fun rpc(fn: String, args: JSONObject = JSONObject()): Any? {
        val r = post(obj("a" to "rpc", "fn" to fn, "args" to args))
        return r.opt("data")
    }

    suspend fun poll(listId: Long, chatRev: Long, afterId: Long, sinceDel: String?): JSONObject =
        post(
            obj(
                "a" to "poll", "list_id" to listId, "chat" to true,
                "chat_rev" to chatRev, "after_id" to afterId, "since_del" to sinceDel,
            )
        ).getJSONObject("data")
}
