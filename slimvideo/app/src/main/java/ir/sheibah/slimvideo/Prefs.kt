package ir.sheibah.slimvideo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("slim", Context.MODE_PRIVATE)

    var profile: Profile
        get() = runCatching { Profile.valueOf(sp.getString("profile", null) ?: "") }
            .getOrDefault(Profile.QUALITY)
        set(v) = sp.edit().putString("profile", v.name).apply()

    var useHevc: Boolean
        get() = sp.getBoolean("hevc", false)
        set(v) = sp.edit().putBoolean("hevc", v).apply()

    var scanAllDcim: Boolean
        get() = sp.getBoolean("all_dcim", false)
        set(v) = sp.edit().putBoolean("all_dcim", v).apply()

    var totalSaved: Long
        get() = sp.getLong("total_saved", 0L)
        set(v) = sp.edit().putLong("total_saved", v).apply()

    fun pending(): List<Swap> = synchronized(LOCK) {
        val raw = sp.getString("pending", null) ?: return emptyList()
        try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Swap(
                    origUri = o.getString("o"),
                    newUri = o.getString("n"),
                    origName = o.getString("name"),
                    origSize = o.getLong("os"),
                    newSize = o.getLong("ns"),
                    dateTaken = o.optLong("t", 0L),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setPending(list: List<Swap>) = synchronized(LOCK) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("o", it.origUri)
                    .put("n", it.newUri)
                    .put("name", it.origName)
                    .put("os", it.origSize)
                    .put("ns", it.newSize)
                    .put("t", it.dateTaken)
            )
        }
        sp.edit().putString("pending", arr.toString()).apply()
    }

    fun addPending(s: Swap) = synchronized(LOCK) {
        setPending(pending() + s)
    }

    private companion object {
        val LOCK = Any()
    }
}
