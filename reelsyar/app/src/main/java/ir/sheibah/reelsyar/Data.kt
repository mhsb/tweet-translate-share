package ir.sheibah.reelsyar

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** زمان‌ها نسبت به ویدیوی اصلی‌اند، پس تغییر برش، زیرنویس‌ها را جابه‌جا نمی‌کند. */
data class Sub(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val id: String = UUID.randomUUID().toString(),
)

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val source: String,
    val durationMs: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val trimStartMs: Long = 0,
    val trimEndMs: Long = durationMs,
    val subs: List<Sub> = emptyList(),
    val caption: String = "",
    val suggestions: List<String> = emptyList(),
    val useLogo: Boolean = true,
    val burnSubs: Boolean = true,
    val output: String = "",
    val published: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("source", source).put("duration", durationMs).put("created", createdAt)
        .put("trimStart", trimStartMs).put("trimEnd", trimEndMs)
        .put("subs", JSONArray(subs.map { JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text) }))
        .put("caption", caption).put("suggestions", JSONArray(suggestions))
        .put("logo", useLogo).put("burn", burnSubs).put("output", output).put("published", published)

    companion object {
        fun fromJson(o: JSONObject): Project {
            val subs = o.getJSONArray("subs")
            val sug = o.getJSONArray("suggestions")
            return Project(
                id = o.getString("id"), source = o.getString("source"), durationMs = o.getLong("duration"),
                createdAt = o.getLong("created"), trimStartMs = o.getLong("trimStart"), trimEndMs = o.getLong("trimEnd"),
                subs = (0 until subs.length()).map {
                    val s = subs.getJSONObject(it)
                    Sub(s.getLong("s"), s.getLong("e"), s.getString("t"))
                },
                caption = o.getString("caption"), suggestions = (0 until sug.length()).map { sug.getString(it) },
                useLogo = o.getBoolean("logo"), burnSubs = o.getBoolean("burn"),
                output = o.getString("output"), published = o.getBoolean("published"),
            )
        }
    }
}

object Repo {
    val projects = mutableStateListOf<Project>()
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "projects.json")
        file = f
        if (f.exists()) runCatching {
            val a = JSONArray(f.readText())
            projects.addAll((0 until a.length()).map { Project.fromJson(a.getJSONObject(it)) })
        }.onFailure { f.copyTo(File(f.path + ".bad"), overwrite = true) }
    }

    fun get(id: String) = projects.firstOrNull { it.id == id }

    fun add(p: Project) { projects.add(0, p); save() }

    fun update(id: String, change: (Project) -> Project) {
        val i = projects.indexOfFirst { it.id == id }
        if (i >= 0) { projects[i] = change(projects[i]); save() }
    }

    fun remove(id: String) { projects.removeAll { it.id == id }; save() }

    private fun save() {
        val f = file ?: return
        val tmp = File(f.path + ".tmp")
        tmp.writeText(JSONArray(projects.map { it.toJson() }).toString())
        tmp.renameTo(f)
    }
}

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inner class Str(val key: String, default: String) {
        var state by mutableStateOf(p.getString(key, default) ?: default)
        fun set(v: String) { state = v; p.edit().putString(key, v).apply() }
    }

    private val items = mapOf(
        "baseUrl" to "",
        "apiKey" to "",
        "sttMode" to "whisper",
        "sttModel" to "whisper-1",
        "chatModel" to "gpt-4o-mini",
        "captionStyle" to "صمیمی و کوتاه، با یک سؤال برای تعامل و ۵ تا ۸ هشتگ فارسی مرتبط",
        "quality" to "FHD",
        "bitrate" to "10",
        "logoCorner" to "tr",
        "logoSize" to "0.18",
        "logoAlpha" to "0.85",
        "subSize" to "0.05",
        "subY" to "-0.45",
        "subBox" to "1",
        "auto" to "1",
    ).mapValues { Str(it.key, it.value) }

    operator fun get(key: String): String = items.getValue(key).state
    operator fun set(key: String, value: String) = items.getValue(key).set(value)
    fun float(key: String) = get(key).toFloatOrNull() ?: 0f
    val hasApi get() = get("baseUrl").isNotBlank() && get("apiKey").isNotBlank()
}
