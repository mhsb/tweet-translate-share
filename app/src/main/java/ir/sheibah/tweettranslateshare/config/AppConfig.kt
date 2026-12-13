package ir.sheibah.tweettranslateshare.config

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

enum class ApiFormat { OPENAI, ANTHROPIC }

/** What happens when a tweet is shared to the app. */
enum class ShareMode {
    /** Background work with one replaceable notification; only the share sheet opens at the end. */
    QUICK,

    /** Full waiting page, then a preview screen where everything can be edited. */
    NORMAL,

    /** Tweets are queued, translated in the background and wait in the app's queue. */
    READING,
}

const val DEFAULT_PROMPT =
    "Translate the tweet into natural, fluent Persian. Keep @mentions, #hashtags, URLs, numbers and " +
        "proper names unchanged (transliterate well-known names to Persian only if conventional). " +
        "Preserve line breaks. Output only the translation, with no explanation."

data class AppConfig(
    /** Free text, e.g. https://example.ir/v1 (stored as typed). */
    val baseUrl: String = "",
    val apiFormat: ApiFormat = ApiFormat.OPENAI,
    /** Stored in EncryptedSharedPreferences only. */
    val apiKey: String = "",
    /** No default model: the user enters the reseller's model name. */
    val model: String = "",
    val extraHeaderName: String = "",
    val extraHeaderValue: String = "",
    val translationPrompt: String = DEFAULT_PROMPT,
    val darkCard: Boolean = false,
    /** Empty = show the chooser. Set to Eitaa's package name once known. */
    val preferredPackage: String = "",
    val captionLimit: Int = 1000,
    val sendPhotosSeparately: Boolean = false,
    val appendOriginalUrl: Boolean = false,
    /** Channel signature / join link etc., added at the very end of the Eitaa post (empty = nothing). */
    val postSignature: String = "",
    /** Text put before the optional note («توضیح») in the post, e.g. «پ.ن.». Empty = nothing. */
    val noteLabel: String = "پ.ن.",
    /** Default: reading mode. */
    val mode: ShareMode = ShareMode.READING,
) {
    val quickMode: Boolean
        get() = mode == ShareMode.QUICK

    /** False when automatic translation cannot run, so the manual (copy/paste) mode is used. */
    val canTranslate: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    // Never print the API key (logs, debugger, crash reports).
    override fun toString(): String =
        "AppConfig(baseUrl=$baseUrl, apiFormat=$apiFormat, model=$model, apiKey=${if (apiKey.isEmpty()) "<empty>" else "<hidden>"})"
}

class AppSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val secure: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "secure_settings",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun load(): AppConfig = AppConfig(
        baseUrl = prefs.getString(K_BASE_URL, "").orEmpty(),
        apiFormat = runCatching {
            ApiFormat.valueOf(prefs.getString(K_API_FORMAT, ApiFormat.OPENAI.name).orEmpty())
        }.getOrDefault(ApiFormat.OPENAI),
        apiKey = secure.getString(K_API_KEY, "").orEmpty(),
        model = prefs.getString(K_MODEL, "").orEmpty(),
        extraHeaderName = prefs.getString(K_HEADER_NAME, "").orEmpty(),
        extraHeaderValue = prefs.getString(K_HEADER_VALUE, "").orEmpty(),
        translationPrompt = prefs.getString(K_PROMPT, DEFAULT_PROMPT).orEmpty().ifBlank { DEFAULT_PROMPT },
        darkCard = prefs.getBoolean(K_DARK_CARD, false),
        preferredPackage = prefs.getString(K_PACKAGE, "").orEmpty(),
        captionLimit = prefs.getInt(K_CAPTION_LIMIT, 1000),
        sendPhotosSeparately = prefs.getBoolean(K_SEND_PHOTOS, false),
        appendOriginalUrl = prefs.getBoolean(K_APPEND_URL, false),
        postSignature = prefs.getString(K_SIGNATURE, "").orEmpty(),
        noteLabel = prefs.getString(K_NOTE_LABEL, "پ.ن.").orEmpty(),
        // Reading mode is the default until the user picks another one.
        mode = prefs.getString(K_MODE, null)?.let { name -> ShareMode.entries.firstOrNull { it.name == name } }
            ?: ShareMode.READING,
    )

    fun save(config: AppConfig) {
        prefs.edit {
            putString(K_BASE_URL, config.baseUrl)
            putString(K_API_FORMAT, config.apiFormat.name)
            putString(K_MODEL, config.model)
            putString(K_HEADER_NAME, config.extraHeaderName)
            putString(K_HEADER_VALUE, config.extraHeaderValue)
            putString(K_PROMPT, config.translationPrompt)
            putBoolean(K_DARK_CARD, config.darkCard)
            putString(K_PACKAGE, config.preferredPackage)
            putInt(K_CAPTION_LIMIT, config.captionLimit)
            putBoolean(K_SEND_PHOTOS, config.sendPhotosSeparately)
            putBoolean(K_APPEND_URL, config.appendOriginalUrl)
            putString(K_SIGNATURE, config.postSignature)
            putString(K_NOTE_LABEL, config.noteLabel)
            putString(K_MODE, config.mode.name)
        }
        secure.edit { putString(K_API_KEY, config.apiKey) }
    }

    private companion object {
        const val K_BASE_URL = "base_url"
        const val K_API_FORMAT = "api_format"
        const val K_API_KEY = "api_key"
        const val K_MODEL = "model"
        const val K_HEADER_NAME = "header_name"
        const val K_HEADER_VALUE = "header_value"
        const val K_PROMPT = "prompt"
        const val K_DARK_CARD = "dark_card"
        const val K_PACKAGE = "preferred_package"
        const val K_CAPTION_LIMIT = "caption_limit"
        const val K_SEND_PHOTOS = "send_photos_separately"
        const val K_APPEND_URL = "append_url"
        const val K_SIGNATURE = "post_signature"
        const val K_NOTE_LABEL = "note_label"
        const val K_MODE = "share_mode"
    }
}
