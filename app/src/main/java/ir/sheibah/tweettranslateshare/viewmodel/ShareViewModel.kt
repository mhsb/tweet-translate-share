package ir.sheibah.tweettranslateshare.viewmodel

import android.app.Application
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
    data class Loading(val step: Step) : ShareUiState
    data class Error(val message: String) : ShareUiState

    /**
     * No API key: the user translates with any chat AI. [prompt] is already on the clipboard.
     * [needMain] / [needQuote] say which parts must come back in the answer.
     */
    data class AwaitingManual(
        val tweet: TweetData,
        val prompt: String,
        val needMain: Boolean,
        val needQuote: Boolean,
        val config: AppConfig,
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
    ) : ShareUiState
}

class ShareViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = AppSettings(app)
    private val renderer = CardRenderer(app)

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Empty)
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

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
        _state.value = ShareUiState.Empty
    }

    /** Keeps the user's edits to the Persian translation. */
    fun updateTranslation(text: String) {
        val current = _state.value as? ShareUiState.Preview ?: return
        _state.value = current.copy(translation = text)
    }

    /**
     * Manual mode: the user pasted (or the clipboard held) the AI's answer.
     * [auto] = picked up automatically (clipboard on return, or typing in the field): only an answer
     * with the exact markers is accepted and a mismatch is silently ignored. An explicit paste
     * (auto = false) also accepts a plain answer when only one part is expected, and reports a mismatch.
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

        _state.value = ShareUiState.Loading(Step.FETCHING)
        val tweet = TweetApi.fetchTweet(id)
        val config = withContext(Dispatchers.IO) { settings.load() }

        val needMain = tweet.text.isNotBlank() && !LanguageUtils.isMostlyPersian(tweet.text)
        val quoteText = tweet.quote?.text.orEmpty()
        val needQuote = quoteText.isNotBlank() && !LanguageUtils.isMostlyPersian(quoteText)

        if ((needMain || needQuote) && !config.canTranslate) {
            // No usable API settings: switch to manual mode and put the prompt on the clipboard.
            val prompt = ManualTranslation.buildPrompt(config.translationPrompt, tweet, needMain, needQuote)
            ShareHelper.copyToClipboard(getApplication(), prompt)
            _state.value = ShareUiState.AwaitingManual(tweet, prompt, needMain, needQuote, config)
            return
        }

        _state.value = ShareUiState.Loading(Step.TRANSLATING)
        val mainTranslation = translateIfNeeded(tweet.text, config)
        val quoteTranslation = translateIfNeeded(quoteText, config)
        finish(tweet, config, mainTranslation, quoteTranslation)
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
        )
    }

    /** Persian text is kept as-is; everything else goes to the configured provider. */
    private suspend fun translateIfNeeded(text: String, config: AppConfig): String {
        if (text.isBlank()) return ""
        if (LanguageUtils.isMostlyPersian(text)) return text
        return LlmClient.translate(config, text)
    }
}
