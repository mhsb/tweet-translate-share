package ir.sheibah.tweettranslateshare.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import ir.sheibah.tweettranslateshare.config.AppConfig
import ir.sheibah.tweettranslateshare.data.TweetData
import ir.sheibah.tweettranslateshare.queue.QueueItem
import ir.sheibah.tweettranslateshare.queue.ReadingQueue
import kotlinx.coroutines.flow.StateFlow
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
        val needParent: Boolean = false,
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
        /** Set when this post comes from the reading queue. */
        val queueId: String? = null,
    ) : ShareUiState {
        /** The full Eitaa post: translation, note, optional tweet URL, signature (last). */
        val caption: String
            get() = listOfNotNull(
                translation.trim().takeIf { it.isNotEmpty() },
                description.trim().takeIf { it.isNotEmpty() }?.let { note ->
                    config.noteLabel.trim().takeIf { it.isNotEmpty() }?.let { "$it $note" } ?: note
                },
                tweet.url.takeIf { config.appendOriginalUrl && it.isNotBlank() },
                signature.trim().takeIf { it.isNotEmpty() },
            ).joinToString("\n\n")
    }
}

/** True for the states that are shown as a bottom panel instead of a full screen. */
val ShareUiState.isPanel: Boolean
    get() = (this is ShareUiState.Loading && panel) || this is ShareUiState.AwaitingManual

/**
 * Thin view of the process-wide [ShareEngine] for the main screen. The engine (not this class)
 * owns the work, so it also runs when only the invisible share receiver is on screen.
 */
class ShareViewModel(app: Application) : AndroidViewModel(app) {

    private val engine = ShareEngine.get(app)

    val state: StateFlow<ShareUiState> = engine.state

    val queue: ReadingQueue = ReadingQueue.get(app)

    fun openQueued(item: QueueItem) = engine.openQueued(item)

    suspend fun previewFor(item: QueueItem): ShareUiState.Preview? = engine.previewFor(item)

    /** Tweet link from the share sheet or pasted in the app: the normal, visible flow. */
    fun submit(input: String) = engine.submit(input, quick = false, panelHint = false)

    fun retry() = engine.retry()

    fun reset() = engine.reset()

    fun updateTranslation(text: String) = engine.updateTranslation(text)

    fun updateDescription(text: String) = engine.updateDescription(text)

    fun updateSignature(text: String) = engine.updateSignature(text)

    fun submitManual(raw: String, auto: Boolean) = engine.submitManual(raw, auto)
}
