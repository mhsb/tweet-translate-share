package ir.sheibah.tweettranslateshare.viewmodel

import android.app.Application
import android.content.Context
import ir.sheibah.tweettranslateshare.card.CardRenderer
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.data.TweetApi
import ir.sheibah.tweettranslateshare.data.TweetData
import ir.sheibah.tweettranslateshare.net.AppException
import ir.sheibah.tweettranslateshare.notify.Notifier
import ir.sheibah.tweettranslateshare.queue.QueueItem
import ir.sheibah.tweettranslateshare.share.ShareHelper
import ir.sheibah.tweettranslateshare.translation.LanguageUtils
import ir.sheibah.tweettranslateshare.translation.LlmClient
import ir.sheibah.tweettranslateshare.translation.ManualTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Process-wide pipeline (fetch, translate, render) shared by the invisible share receiver and the
 * main screen. It lives in the application scope, so the work continues even when no screen is
 * showing; that is what makes the quick mode (background work + notifications) possible.
 */
class ShareEngine private constructor(private val app: Application) {

    companion object {
        @Volatile
        private var instance: ShareEngine? = null

        fun get(context: Context): ShareEngine =
            instance ?: synchronized(this) {
                instance ?: ShareEngine(context.applicationContext as Application).also { instance = it }
            }
    }

    private val settings = AppSettings(app)
    private val renderer = CardRenderer(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val notifier = Notifier(app)

    private val _state = MutableStateFlow<ShareUiState>(ShareUiState.Empty)
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    /** True while the current tweet is handled in quick mode (notifications instead of a waiting page). */
    @Volatile
    var quick: Boolean = false
        private set

    /** Set by the share receiver: true while it is on screen and can open the share sheet. */
    @Volatile
    var uiResumed: Boolean = false

    private var job: Job? = null
    private var lastInput: String = ""

    /**
     * Starts handling a tweet. The state becomes fresh ([ShareUiState.Loading]) immediately, so a
     * screen never sees the result of a previous tweet.
     * [panelHint]: automatic translation cannot run, so the compact manual panel is used.
     */
    fun submit(input: String, quick: Boolean, panelHint: Boolean) {
        val text = input.trim()
        if (text.isEmpty()) return
        lastInput = text
        this.quick = quick
        emit(ShareUiState.Loading(Step.FETCHING, panel = panelHint))
        launchGuarded { runPipeline(text) }
    }

    /** Retry from the full app: always the normal (visible) flow. */
    fun retry() {
        if (lastInput.isNotEmpty()) submit(lastInput, quick = false, panelHint = false)
    }

    fun reset() {
        job?.cancel()
        notifier.cancel()
        quick = false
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
            needParent = current.needParent,
        )
        if (parsed == null) {
            if (!auto) {
                val markers = ManualTranslation.expectedMarkers(current.needMain, current.needQuote, current.needParent)
                _state.value = current.copy(error = "قالب پاسخ درست نیست؛ باید بخش‌های $markers در آن باشد.")
            }
            return
        }
        launchGuarded {
            val tweet = current.tweet
            val main = if (current.needMain) parsed.main.orEmpty() else tweet.text
            val quoteText = tweet.quote?.text.orEmpty()
            val quote = if (current.needQuote) parsed.quote.orEmpty() else quoteText
            val parent = if (current.needParent) parsed.parent.orEmpty() else tweet.parent?.text.orEmpty()
            val author = parsed.author.orEmpty().substringBefore('(').substringBefore('@').trim()
            finish(tweet, current.config, main, quote, parent, author)
        }
    }

    /** Publishes a pipeline state and, in quick mode, mirrors it into the (single) notification. */
    private fun emit(state: ShareUiState) {
        _state.value = state
        if (!quick) return
        when (state) {
            is ShareUiState.Loading -> notifier.progress(state.step)
            is ShareUiState.AwaitingManual -> notifier.waitingForManual()
            is ShareUiState.Error -> notifier.error(state.message, lastInput)
            // Preview: the receiver opens the share sheet itself; the "ready" notification is only
            // needed when no screen is available to do that.
            is ShareUiState.Preview -> if (!uiResumed) notifier.ready()
            ShareUiState.Empty -> Unit
        }
    }

    private fun launchGuarded(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppException) {
                emit(ShareUiState.Error(e.message ?: "خطای نامشخص"))
            } catch (e: Exception) {
                emit(ShareUiState.Error("خطای غیرمنتظره: ${e.javaClass.simpleName}: ${e.message}"))
            }
        }
    }

    private suspend fun runPipeline(input: String) {
        val id = TweetApi.extractTweetId(input)
            ?: throw AppException("لینک توییت پیدا نشد. لینک x.com یا twitter.com را بفرستید.")

        // Settings first: without usable API settings the compact manual panel is shown right away,
        // otherwise the full waiting page (or only notifications in quick mode).
        val config = withContext(Dispatchers.IO) { settings.load() }
        emit(ShareUiState.Loading(Step.FETCHING, panel = !config.canTranslate))
        val tweet = TweetApi.fetchTweet(id)

        val needMain = tweet.text.isNotBlank() && !LanguageUtils.isMostlyPersian(tweet.text)
        val quoteText = tweet.quote?.text.orEmpty()
        val needQuote = quoteText.isNotBlank() && !LanguageUtils.isMostlyPersian(quoteText)
        val parentText = tweet.parent?.text.orEmpty()
        val needParent = parentText.isNotBlank() && !LanguageUtils.isMostlyPersian(parentText)

        if ((needMain || needQuote || needParent) && !config.canTranslate) {
            enterManual(tweet, config, needMain, needQuote, needParent, "کلید یا تنظیمات ترجمهٔ خودکار کامل نیست.")
            return
        }

        emit(ShareUiState.Loading(Step.TRANSLATING))
        val mainTranslation: String
        val quoteTranslation: String
        val parentTranslation: String
        try {
            mainTranslation = translateIfNeeded(tweet.text, config)
            quoteTranslation = translateIfNeeded(quoteText, config)
            parentTranslation = translateIfNeeded(parentText, config)
        } catch (e: AppException) {
            // The key does not work for some reason (bad key, quota, network...): fall back to manual.
            val firstLine = e.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(100)
            enterManual(tweet, config, needMain, needQuote, needParent, "ترجمهٔ خودکار انجام نشد: $firstLine")
            return
        }
        finish(tweet, config, mainTranslation, quoteTranslation, parentTranslation)
    }

    /** Copies the prompt to the clipboard and shows the manual panel. */
    private fun enterManual(tweet: TweetData, config: AppConfig, needMain: Boolean, needQuote: Boolean, needParent: Boolean, reason: String) {
        val prompt = ManualTranslation.buildPrompt(config.translationPrompt, tweet, needMain, needQuote, needParent)
        ShareHelper.copyToClipboard(app, prompt)
        emit(ShareUiState.AwaitingManual(tweet, prompt, needMain, needQuote, needParent, config, reason = reason))
    }

    /** Shared tail of all paths: build the caption text, render the card, show the preview. */
    private suspend fun finish(tweet: TweetData, config: AppConfig, mainTranslation: String, quoteTranslation: String, parentTranslation: String, author: String = "") {
        emit(ShareUiState.Loading(Step.RENDERING))
        emit(buildPreview(tweet, config, mainTranslation, quoteTranslation, parentTranslation, queueId = null, author = author))
    }

    private suspend fun buildPreview(
        tweet: TweetData,
        config: AppConfig,
        mainTranslation: String,
        quoteTranslation: String,
        parentTranslation: String,
        queueId: String?,
        author: String = "",
        parentAuthor: String = "",
    ): ShareUiState.Preview {
        val translation = composeTranslation(tweet, mainTranslation, quoteTranslation, parentTranslation, author, parentAuthor)
        val rendered = renderer.render(tweet, config.darkCard, ShareHelper.shareDir(app))
        return ShareUiState.Preview(
            tweet = tweet,
            cardFile = rendered.cardFile,
            photoFiles = rendered.photoFiles,
            translation = translation,
            alreadyPersian = LanguageUtils.isMostlyPersian(tweet.text),
            config = config,
            signature = config.postSignature,
            queueId = queueId,
        )
    }

    /** Preview (card + text) of a translated queue item, without touching the screen state. */
    suspend fun previewFor(item: QueueItem): ShareUiState.Preview? {
        val tweet = item.tweet ?: return null
        val config = withContext(Dispatchers.IO) { settings.load() }
        val main = if (item.needMain) item.trMain else tweet.text
        val quote = if (item.needQuote) item.trQuote else tweet.quote?.text.orEmpty()
        val parent = if (item.needParent) item.trParent else tweet.parent?.text.orEmpty()
        return buildPreview(tweet, config, main, quote, parent, queueId = item.id, author = item.trAuthor, parentAuthor = item.trParentAuthor)
    }

    /** Opens a queue item in the full preview screen (to edit the text, add a note...). */
    fun openQueued(item: QueueItem) {
        quick = false
        lastInput = item.input
        emit(ShareUiState.Loading(Step.RENDERING))
        launchGuarded {
            val preview = previewFor(item) ?: throw AppException("این توییت هنوز ترجمه نشده است.")
            emit(preview)
        }
    }

    /** Persian text is kept as-is; everything else goes to the configured provider. */
    private suspend fun translateIfNeeded(text: String, config: AppConfig): String {
        if (text.isBlank()) return ""
        if (LanguageUtils.isMostlyPersian(text)) return text
        return LlmClient.translate(config, text)
    }
}

/** Persian text of a post: the translation, then the quoted tweet's translation (if any). */
internal fun composeTranslation(
    tweet: TweetData,
    mainTranslation: String,
    quoteTranslation: String,
    parentTranslation: String = "",
    author: String = "",
    parentAuthor: String = "",
): String {
    fun label(name: String, original: String, handle: String): String =
        "${name.ifBlank { original.ifBlank { handle } }} (@$handle)"
    val parentBlock = tweet.parent?.takeIf { it.text.isNotBlank() }?.let { parent ->
        "— در پاسخ به ${label(parentAuthor, parent.authorName, parent.handle)}:\n$parentTranslation"
    }
    // The author's name (Persian script when the AI gave it) opens the tweet's own text.
    val authorLine = label(author, tweet.authorName, tweet.handle)
    val quoteBlock = tweet.quote?.takeIf { it.text.isNotBlank() }?.let { quote ->
        "— نقل‌قول از @${quote.handle}:\n$quoteTranslation"
    }
    return listOfNotNull(parentBlock, mainTranslation.takeIf { it.isNotBlank() }?.let { "$authorLine:\n$it" }, quoteBlock).joinToString("\n\n")
}
