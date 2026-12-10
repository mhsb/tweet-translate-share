package ir.sheibah.tweettranslateshare.translation

import ir.sheibah.tweettranslateshare.config.ApiFormat
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.DEFAULT_PROMPT
import ir.sheibah.tweettranslateshare.net.AppException
import ir.sheibah.tweettranslateshare.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Talks to the user's own reseller/proxy endpoint. Nothing is hardcoded: the base URL,
 * format, key and model all come from [AppConfig] (set in Settings).
 * The API key is never logged or included in error messages.
 */
object LlmClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    suspend fun translate(config: AppConfig, text: String): String {
        val system = config.translationPrompt.ifBlank { DEFAULT_PROMPT }
        val result = complete(config, system, text).trim()
        if (result.isBlank()) throw AppException("مدل ترجمه‌ای برنگرداند (پاسخ خالی).")
        return result
    }

    /** Settings "Test connection": tiny request, raw error shown to the user on failure. */
    suspend fun testConnection(config: AppConfig): String =
        translate(config, "Hello, this is a connection test. Please translate it.")

    private suspend fun complete(config: AppConfig, system: String, user: String): String {
        validate(config)
        val base = config.baseUrl.trim().trimEnd('/')

        val (url, payload) = when (config.apiFormat) {
            ApiFormat.OPENAI -> "$base/chat/completions" to buildJsonObject {
                put("model", config.model.trim())
                put("temperature", 0.2)
                putJsonArray("messages") {
                    addJsonObject { put("role", "system"); put("content", system) }
                    addJsonObject { put("role", "user"); put("content", user) }
                }
            }
            ApiFormat.ANTHROPIC -> "$base/messages" to buildJsonObject {
                put("model", config.model.trim())
                put("max_tokens", 2048)
                put("system", system)
                putJsonArray("messages") {
                    addJsonObject { put("role", "user"); put("content", user) }
                }
            }
        }

        val builder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .header("Content-Type", "application/json")

        when (config.apiFormat) {
            ApiFormat.OPENAI -> builder.header("Authorization", "Bearer ${config.apiKey.trim()}")
            ApiFormat.ANTHROPIC -> builder
                .header("x-api-key", config.apiKey.trim())
                .header("anthropic-version", "2023-06-01")
        }
        if (config.extraHeaderName.isNotBlank()) {
            builder.header(config.extraHeaderName.trim(), config.extraHeaderValue.trim())
        }

        val body = execute(builder.build())
        return parse(config.apiFormat, body)
    }

    /** One automatic retry on network failure or HTTP 429 / 5xx. Timeout comes from the client (60 s read). */
    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (attempt in 0..1) {
            try {
                Http.client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) return@withContext body
                    val error = AppException("HTTP ${response.code}\n${body.take(500)}")
                    if (response.code == 429 || response.code >= 500) {
                        lastError = error
                    } else {
                        throw error
                    }
                }
            } catch (e: IOException) {
                lastError = AppException("خطای شبکه: ${e.message}", e)
            }
            if (attempt == 0) delay(1500)
        }
        throw lastError ?: AppException("خطای نامشخص در ارتباط با سرویس.")
    }

    private fun parse(format: ApiFormat, body: String): String {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw AppException("پاسخ سرویس قابل خواندن نیست:\n${body.take(300)}") }

        root["error"]?.let { err ->
            val message = (err as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: err.toString()
            throw AppException("خطای سرویس: $message")
        }

        val text: String? = when (format) {
            ApiFormat.OPENAI -> root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull
            ApiFormat.ANTHROPIC -> root["content"]?.jsonArray
                ?.filter { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "text" }
                ?.joinToString("\n") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        }
        return text ?: throw AppException("پاسخ سرویس متن ترجمه نداشت:\n${body.take(300)}")
    }

    private fun validate(config: AppConfig) {
        if (config.baseUrl.isBlank()) throw AppException("آدرس پایه (Base URL) در تنظیمات خالی است.")
        if (config.apiKey.isBlank()) throw AppException("کلید API در تنظیمات خالی است.")
        if (config.model.isBlank()) throw AppException("نام مدل در تنظیمات خالی است.")
    }
}
