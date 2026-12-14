package ir.sheibah.reelsyar

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** سرویس‌های سازگار با OpenAI (مناسب واسطه‌های ایرانی). */
object Ai {
    private fun post(s: Settings, path: String, type: String, write: (java.io.OutputStream) -> Unit): String {
        val base = s["baseUrl"].trim().trimEnd('/')
        require(base.startsWith("https://")) { "آدرس API باید با https:// شروع شود" }
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 30_000
            c.readTimeout = 300_000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer " + s["apiKey"].trim())
            c.setRequestProperty("Content-Type", type)
            c.setChunkedStreamingMode(64 * 1024)
            c.outputStream.use(write)
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(code in 200..299) { "خطای سرویس ($code): ${body.take(300)}" }
            return body
        } finally {
            c.disconnect()
        }
    }

    private fun chat(s: Settings, content: Any): String {
        val body = JSONObject()
            .put("model", s["chatModel"].trim())
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val res = post(s, "/chat/completions", "application/json") { it.write(body.toString().toByteArray()) }
        return JSONObject(res).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    /** خروجی: زمان‌ها نسبت به ابتدای فایل صوتی. */
    fun transcribe(s: Settings, wav: File, lengthMs: Long): List<Sub> {
        val segments = if (s["sttMode"] == "whisper") whisper(s, wav) else chatAudio(s, wav)
        val subs = segments
            .mapNotNull {
                val start = (it.getDouble("start") * 1000).toLong().coerceIn(0, lengthMs)
                val end = (it.getDouble("end") * 1000).toLong().coerceIn(0, lengthMs)
                val text = it.getString("text").trim()
                if (text.isEmpty() || end <= start) null else Sub(start, end, text)
            }
            .flatMap { splitLong(it) }
        check(subs.isNotEmpty()) { "گفتاری تشخیص داده نشد" }
        return subs
    }

    private fun whisper(s: Settings, wav: File): List<JSONObject> {
        val boundary = "----reelsyar" + System.nanoTime()
        val res = post(s, "/audio/transcriptions", "multipart/form-data; boundary=$boundary") { out ->
            fun w(t: String) = out.write(t.toByteArray())
            listOf("model" to s["sttModel"].trim(), "language" to "fa", "response_format" to "verbose_json")
                .forEach { (k, v) -> w("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n") }
            w("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
            wav.inputStream().use { it.copyTo(out) }
            w("\r\n--$boundary--\r\n")
        }
        val a = JSONObject(res).optJSONArray("segments")
            ?: error("این مدل زمان‌بندی برنمی‌گرداند؛ در تنظیمات روش «چت صوتی» را امتحان کنید")
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun chatAudio(s: Settings, wav: File): List<JSONObject> {
        val prompt = "این صدای فارسی را جمله‌به‌جمله رونویسی کن. فقط یک آرایه JSON برگردان به شکل " +
            "[{\"start\":0.0,\"end\":2.5,\"text\":\"...\"}] که start و end زمان دقیق به ثانیه‌اند. هیچ توضیحی ننویس."
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(
                JSONObject().put("type", "input_audio").put(
                    "input_audio",
                    JSONObject().put("data", Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)).put("format", "wav"),
                ),
            )
        val res = chat(s, content)
        val from = res.indexOf('[')
        val to = res.lastIndexOf(']')
        check(from >= 0 && to > from) { "پاسخ مدل قابل خواندن نبود" }
        val a = JSONArray(res.substring(from, to + 1))
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    /** جمله‌های خیلی بلند را روی مرز کلمه‌ها می‌شکند و زمان را به نسبت طول تقسیم می‌کند. */
    private fun splitLong(sub: Sub, max: Int = 70): List<Sub> {
        if (sub.text.length <= max) return listOf(sub)
        val parts = mutableListOf<String>()
        var line = ""
        for (word in sub.text.split(' ')) {
            if (line.isNotEmpty() && line.length + word.length + 1 > max) { parts.add(line); line = "" }
            line = if (line.isEmpty()) word else "$line $word"
        }
        if (line.isNotEmpty()) parts.add(line)
        val total = parts.sumOf { it.length }
        var at = sub.startMs
        return parts.map {
            val end = (at + (sub.endMs - sub.startMs) * it.length / total).coerceAtMost(sub.endMs)
            Sub(at, end, it).also { at = end }
        }
    }

    fun captions(s: Settings, transcript: String): List<String> {
        val prompt = "برای یک ویدیوی اینستاگرام سه پیشنهاد کپشن فارسی بنویس.\nسبک: ${s["captionStyle"]}\n" +
            "فقط JSON برگردان: {\"captions\":[\"...\",\"...\",\"...\"]}\n\nمتن گفتار ویدیو:\n$transcript"
        val res = chat(s, prompt)
        val from = res.indexOf('{')
        val to = res.lastIndexOf('}')
        check(from >= 0 && to > from) { "پاسخ مدل قابل خواندن نبود" }
        val a = JSONObject(res.substring(from, to + 1)).getJSONArray("captions")
        return (0 until a.length()).map { a.getString(it) }
    }
}
