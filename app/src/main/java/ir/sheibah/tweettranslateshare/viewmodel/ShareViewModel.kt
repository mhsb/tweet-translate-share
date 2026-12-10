package ir.sheibah.tweettranslateshare.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.sheibah.tweettranslateshare.card.CardRenderer
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.data.TweetApi
import ir.sheibah.tweettranslateshare.data.TweetData
import ir.sheibah.tweettranslateshare.net.AppException
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.translation.LanguageUtils
import ir.sheibah.tweettranslateshare.translation.LlmClient
import ir.sheibah.tweettranslateshare.translation.ManualTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Step { FETCHING, TRANSLATING, RENDERING }

sealed interface ShareUiState {
    data object Empty : ShareUiState

    /**
     * [panel] = automatic translation cannot run (no usable API settings), so instead of a full
     * waiting page a compact bottom panel is shown while the tweet is being fetched.
     */
    data class Loading(val step: Step, val panel: Boolean = false) : ShareUiState

    data class Error(val message: String) : ShareUiState

    /**
     * Automatic translation is not possible (no key, or the request failed): the user translates
     * with any chat AI. [prompt] is already on the clipboard. [reason] tells why, [error] reports
     * an answer that did not match the expected format.
     */
    data class AwaitingManual(
        val tweet: TweetData,
        val prompt: String,
        val needMain: Boolean,
        val needQuote: Boolean,
        val config: AppConfig,
        val reason: String? = null,
        val error: String? = null,
    ) : ShareUiState

    data class Preview(
        val tweet: TweetData,
        val cardFile: File,
        val photoFiles: List<File>,
        val translation: String,
        /** True when the tweet was already Persian, so no translation was requested. */
        val alreadyPersian: Boolean,
        val config: AppConfig,
        /** Optional note written by the user; goes right after the translation. */
        val description: String = "",
        /** Channel signature for this post; starts as the default from Settings, editable per post. */
        val signature: String = "",
    ) : ShareUiState {
        /** The full Eitaa post: translation, note, optional tweet URL, signature (last). */
        val caption: String
            get() = listOfNotNull(
                translation.trim().takeIf { it.isNotEmpty() },
                description.trim().takeIf { it.isNotEmpty() },
                tweet.url.takeIf { config.appendOriginalUrl && it.isNotBlank() },
                signature.trim().takeIf { it.isNotEmpty() },
            ).joinToString("\n\n")
    }
}

/** True for the states that are shown as a bottom panel instead of a full screen. */
val ShareUiState.isPanel: Boolean
    get() = (this is ShareUiState.Loading && panel) || this is ShareUiState.AwaitingManual

class ShareViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = AppSettings(app)
    private val renderer = CardRenderer(app)

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Empty)
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    /** True while handling a tweet received through the Android share sheet. */
    var fromShare by mutableStateOf(false)

    private var job: Job? = null
    private var lastInput: String = ""

    /** Entry point for shared text (Android share) and manually pasted links. */
    fun submit(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        lastInput = text
        launchGuarded { runPipeline(text) }
    }

    fun retry() {
        if (lastInput.isNotEmpty()) submit(lastInput)
    }

    fun reset() {
        job?.cancel()
        fromShare = false
        _state.value = ShareUiState.Empty
    }

    /** Keeps the user's edits to the Persian translation. */
    fun updateTranslation(text: String) {
        val current = _state.value as? ShareUiState.Preview ?: return
        _state.value = current.copy(translation = text)
    }

    fun updateDescription(text: String) {
        val current = _state.value as? ShareUiState.Preview ?: return
        _state.value = current.copy(description = text)
    }

    fun updateSignature(text: String) {
        val current = _state.value as? ShareUiState.Preview ?: return
        _state.value = current.copy(signature = text)
    }

    /**
     * Manual mode: the AI's answer arrived (clipboard on return, or pasted).
     * [auto] = picked up automatically: only an answer with the exact markers is accepted and a
     * mismatch is silently ignored. Otherwise (the user just came back from the AI app) a plain
     * answer is also accepted when only one part is expected, and a mismatch is reported.
     */
    fun submitManual(raw: String, auto: Boolean) {
        val current = _state.value as? ShareUiState.AwaitingManual ?: return
        if (raw.isBlank()) return
        val parsed = ManualTranslation.parse(
            raw = raw,
            needMain = current.needMain,
            needQuote = current.needQuote,
            allowUnmarked = !auto,
        )
        if (parsed == null) {
            if (!auto) {
                val markers = ManualTranslation.expectedMarkers(current.needMain, current.needQuote)
                _state.value = current.copy(error = "قالب پاسخ درست نیست؛ باید بخش‌های $markers در آن باشد.")
            }
            return
        }
        launchGuarded {
            val tweet = current.tweet
            val main = if (current.needMain) parsed.main.orEmpty() else tweet.text
            val quoteText = tweet.quote?.text.orEmpty()
            val quote = if (current.needQuote) parsed.quote.orEmpty() else quoteText
            finish(tweet, current.config, main, quote)
        }
    }

    private fun launchGuarded(block: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppException) {
                _state.value = ShareUiState.Error(e.message ?: "خطای نامشخص")
            } catch (e: Exception) {
                _state.value = ShareUiState.Error("خطای غیرمنتظره: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private suspend fun runPipeline(input: String) {
        val id = TweetApi.extractTweetId(input)
            ?: throw AppException("لینک توییت پیدا نشد. لینک x.com یا twitter.com را بفرستید.")

        // Settings first: without usable API settings the compact manual panel is shown right away,
        // otherwise the full waiting page.
        val config = withContext(Dispatchers.IO) { settings.load() }
        _state.value = ShareUiState.Loading(Step.FETCHING, panel = !config.canTranslate)
        val tweet = TweetApi.fetchTweet(id)

        val needMain = tweet.text.isNotBlank() && !LanguageUtils.isMostlyPersian(tweet.text)
        val quoteText = tweet.quote?.text.orEmpty()
        val needQuote = quoteText.isNotBlank() && !LanguageUtils.isMostlyPersian(quoteText)

        if ((needMain || needQuote) && !config.canTranslate) {
            enterManual(tweet, config, needMain, needQuote, "کلید یا تنظیمات ترجمهٔ خودکار کامل نیست.")
            return
        }

        _state.value = ShareUiState.Loading(Step.TRANSLATING)
        val mainTranslation: String
        val quoteTranslation: String
        try {
            mainTranslation = translateIfNeeded(tweet.text, config)
            quoteTranslation = translateIfNeeded(quoteText, config)
        } catch (e: AppException) {
            // The key does not work for some reason (bad key, quota, network...): fall back to manual.
            val firstLine = e.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(100)
            enterManual(tweet, config, needMain, needQuote, "ترجمهٔ خودکار انجام نشد: $firstLine")
            return
        }
        finish(tweet, config, mainTranslation, quoteTranslation)
    }

    /** Copies the prompt to the clipboard and shows the manual panel. */
    private fun enterManual(tweet: TweetData, config: AppConfig, needMain: Boolean, needQuote: Boolean, reason: String) {
        val prompt = ManualTranslation.buildPrompt(config.translationPrompt, tweet, needMain, needQuote)
        ShareHelper.copyToClipboard(getApplication(), prompt)
        _state.value = ShareUiState.AwaitingManual(tweet, prompt, needMain, needQuote, config, reason = reason)
    }

    /** Shared tail of both modes: build the caption text, render the card, show the preview. */
    private suspend fun finish(tweet: TweetData, config: AppConfig, mainTranslation: String, quoteTranslation: String) {
        val quoteBlock = tweet.quote?.takeIf { it.text.isNotBlank() }?.let { quote ->
            "— نقل‌قول از @${quote.handle}:\n$quoteTranslation"
        }
        val translation = listOfNotNull(mainTranslation.takeIf { it.isNotBlank() }, quoteBlock)
            .joinToString("\n\n")

        _state.value = ShareUiState.Loading(Step.RENDERING)
        val rendered = renderer.render(tweet, config.darkCard, ShareHelper.shareDir(getApplication()))

        _state.value = ShareUiState.Preview(
            tweet = tweet,
            cardFile = rendered.cardFile,
            photoFiles = rendered.photoFiles,
            translation = translation,
            alreadyPersian = LanguageUtils.isMostlyPersian(tweet.text),
            config = config,
            signature = config.postSignature,
        )
    }

    /** Persian text is kept as-is; everything else goes to the configured provider. */
    private suspend fun translateIfNeeded(text: String, config: AppConfig): String {
        if (text.isBlank()) return ""
        if (LanguageUtils.isMostlyPersian(text)) return text
        return LlmClient.translate(config, text)
    }
}
