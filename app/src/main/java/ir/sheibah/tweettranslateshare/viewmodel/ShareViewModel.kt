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
        job?.cancel()
        job = viewModelScope.launch { runPipeline(text) }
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

    private suspend fun runPipeline(input: String) {
        try {
            val id = TweetApi.extractTweetId(input)
                ?: throw AppException("لینک توییت پیدا نشد. لینک x.com یا twitter.com را بفرستید.")

            _state.value = ShareUiState.Loading(Step.FETCHING)
            val tweet = TweetApi.fetchTweet(id)
            val config = withContext(Dispatchers.IO) { settings.load() }

            _state.value = ShareUiState.Loading(Step.TRANSLATING)
            val alreadyPersian = LanguageUtils.isMostlyPersian(tweet.text)
            val mainTranslation = translateIfNeeded(tweet.text, config)

            val quoteBlock = tweet.quote?.takeIf { it.text.isNotBlank() }?.let { quote ->
                val quoteTranslation = translateIfNeeded(quote.text, config)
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
                alreadyPersian = alreadyPersian,
                config = config,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            _state.value = ShareUiState.Error(e.message ?: "خطای نامشخص")
        } catch (e: Exception) {
            _state.value = ShareUiState.Error("خطای غیرمنتظره: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Persian text is kept as-is; everything else goes to the configured provider. */
    private suspend fun translateIfNeeded(text: String, config: AppConfig): String {
        if (text.isBlank()) return ""
        if (LanguageUtils.isMostlyPersian(text)) return text
        return LlmClient.translate(config, text)
    }
}
