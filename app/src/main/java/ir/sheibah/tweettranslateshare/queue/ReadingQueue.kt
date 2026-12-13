package ir.sheibah.tweettranslateshare.queue

import android.app.Application
import android.content.Context
import ir.sheibah.tweettranslateshare.config.AppSettings
import ir.sheibah.tweettranslateshare.data.TweetApi
import ir.sheibah.tweettranslateshare.net.AppException
import ir.sheibah.tweettranslateshare.translation.LanguageUtils
import ir.sheibah.tweettranslateshare.translation.LlmClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class Enqueue { ADDED, DUPLICATE, INVALID }

/** The prompt for the manual batch translation and the ids of the items it covers. */
data class BatchPrompt(val prompt: String, val ids: List<String>)

data class BatchResult(val applied: Int, val total: Int)

/**
 * Reading mode: shared tweets are stored here, translated one after another in the background and
 * wait until the user sends them to Eitaa (or archives / deletes them).
 *
 * Process-wide singleton on the application scope (like the share engine). The queue is saved to a
 * small JSON file after every change. Items that were being processed when the process died are
 * picked up again on the next start.
 */
class ReadingQueue private constructor(private val app: Application) {

    companion object {
        @Volatile
        private var instance: ReadingQueue? = null

        fun get(context: Context): ReadingQueue =
            instance ?: synchronized(this) {
                instance ?: ReadingQueue(context.applicationContext as Application).also { instance = it }
            }
    }

    private val settings = AppSettings(app)
    private val store = QueueStore(File(app.filesDir, "reading_queue.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val saveLock = Mutex()

    private var nextSeq: Int
    private val _items: MutableStateFlow<List<QueueItem>>
    val items: StateFlow<List<QueueItem>>

    private var worker: Job? = null

    init {
        val loaded = store.load()
        nextSeq = loaded.nextSeq
        _items = MutableStateFlow(
            loaded.items.map { if (it.status == ItemStatus.PROCESSING) it.copy(status = ItemStatus.PENDING) else it },
        )
        items = _items.asStateFlow()
        kick()
    }

    fun queuedCount(): Int = _items.value.count { it.bucket == Bucket.QUEUE }

    fun get(id: String): QueueItem? = _items.value.firstOrNull { it.id == id }

    // ---- adding ----

    fun enqueue(input: String): Enqueue {
        val tweetId = TweetApi.extractTweetId(input) ?: return Enqueue.INVALID
        if (_items.value.any { it.tweetId == tweetId }) return Enqueue.DUPLICATE
        val item = QueueItem(
            id = UUID.randomUUID().toString(),
            seq = nextSeq++,
            input = input.trim(),
            tweetId = tweetId,
            addedAt = System.currentTimeMillis(),
        )
        _items.update { it + item }
        persist()
        kick()
        return Enqueue.ADDED
    }

    // ---- user actions ----

    /** Moves an item to the archive. Returns the item as it was (for undo), or null if unknown. */
    fun archive(id: String): QueueItem? = change(id) { it.copy(bucket = Bucket.ARCHIVE) }

    fun restore(id: String): QueueItem? = change(id) { it.copy(bucket = Bucket.QUEUE) }

    fun delete(id: String): QueueItem? {
        val old = get(id) ?: return null
        _items.update { list -> list.filterNot { it.id == id } }
        persist()
        return old
    }

    /** Puts an item back exactly as it was (undo of archive / restore / delete). */
    fun reinsert(item: QueueItem) {
        _items.update { list -> list.filterNot { it.id == item.id } + item }
        persist()
        kick()
    }

    fun markSent(id: String) {
        change(id) { it.copy(sentAt = System.currentTimeMillis()) }
    }

    /** Tries the automatic path again for one item. */
    fun retry(id: String) {
        change(id) { it.copy(status = ItemStatus.PENDING, message = null) }
        kick()
    }

    /** Tries the automatic path again for everything that failed or waits for manual translation. */
    fun retryAllFailed() {
        _items.update { list ->
            list.map {
                if (it.bucket == Bucket.QUEUE && (it.status == ItemStatus.NEEDS_MANUAL || it.status == ItemStatus.ERROR)) {
                    it.copy(status = ItemStatus.PENDING, message = null)
                } else {
                    it
                }
            }
        }
        persist()
        kick()
    }

    private fun change(id: String, transform: (QueueItem) -> QueueItem): QueueItem? {
        val old = get(id) ?: return null
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
        persist()
        return old
    }

    // ---- manual batch translation ----

    /** Builds the one prompt for all items that wait for manual translation (null when there are none). */
    suspend fun batchPrompt(): BatchPrompt? {
        val targets = _items.value
            .filter { it.bucket == Bucket.QUEUE && it.status == ItemStatus.NEEDS_MANUAL && it.tweet != null }
            .sortedBy { it.seq }
        if (targets.isEmpty()) return null
        val config = withContext(Dispatchers.IO) { settings.load() }
        return BatchPrompt(BatchTranslation.buildPrompt(config.translationPrompt, targets), targets.map { it.id })
    }

    /**
     * Applies the AI's JSON answer to the items of [ids]. Returns null when the text has no usable
     * JSON; otherwise how many items were completed. An item is completed only when every part it
     * needs came back, so a partial answer never produces a half-translated item.
     */
    fun applyBatch(raw: String, ids: List<String>): BatchResult? {
        val parsed = BatchTranslation.parse(raw) ?: return null
        var applied = 0
        _items.update { list ->
            applied = 0
            list.map { item ->
                val entry = parsed[item.seq]
                if (item.id !in ids || item.status != ItemStatus.NEEDS_MANUAL || entry == null) return@map item
                val main = entry.tweet?.trim().orEmpty()
                val quote = entry.quote?.trim().orEmpty()
                val parent = entry.parent?.trim().orEmpty()
                if ((item.needMain && main.isEmpty()) || (item.needQuote && quote.isEmpty()) ||
                    (item.needParent && parent.isEmpty())
                ) {
                    return@map item
                }
                applied++
                item.copy(
                    status = ItemStatus.TRANSLATED,
                    trMain = if (item.needMain) main else "",
                    trQuote = if (item.needQuote) quote else "",
                    trParent = if (item.needParent) parent else "",
                    trAuthor = authorName(entry.author),
                    trParentAuthor = authorName(entry.parentAuthor),
                    message = null,
                )
            }
        }
        if (applied > 0) persist()
        return BatchResult(applied, ids.size)
    }

    /** The AI sometimes repeats the @handle; keep only the name. */
    private fun authorName(raw: String?): String =
        raw.orEmpty().substringBefore('(').substringBefore('@').trim()

    // ---- background worker ----

    private fun kick() {
        if (worker?.isActive == true) return
        worker = scope.launch { processLoop() }
    }

    private suspend fun processLoop() {
        while (true) {
            val next = _items.value.filter { it.status == ItemStatus.PENDING }.minByOrNull { it.seq } ?: return
            processOne(next.id)
        }
    }

    private fun update(id: String, transform: (QueueItem) -> QueueItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
        persist()
    }

    private suspend fun processOne(id: String) {
        update(id) { it.copy(status = ItemStatus.PROCESSING, message = null) }
        val item = get(id) ?: return
        try {
            val config = withContext(Dispatchers.IO) { settings.load() }
            val tweet = item.tweet ?: TweetApi.fetchTweet(item.tweetId)

            val quoteText = tweet.quote?.text.orEmpty()
            val needMain = tweet.text.isNotBlank() && !LanguageUtils.isMostlyPersian(tweet.text)
            val needQuote = quoteText.isNotBlank() && !LanguageUtils.isMostlyPersian(quoteText)
            val parentText = tweet.parent?.text.orEmpty()
            val needParent = parentText.isNotBlank() && !LanguageUtils.isMostlyPersian(parentText)

            if (!needMain && !needQuote && !needParent) {
                update(id) {
                    it.copy(tweet = tweet, needMain = false, needQuote = false, needParent = false, status = ItemStatus.TRANSLATED)
                }
                return
            }
            if (!config.canTranslate) {
                update(id) {
                    it.copy(
                        tweet = tweet, needMain = needMain, needQuote = needQuote, needParent = needParent,
                        status = ItemStatus.NEEDS_MANUAL,
                        message = "کلید یا تنظیمات ترجمهٔ خودکار کامل نیست؛ منتظر ترجمهٔ دستی.",
                    )
                }
                return
            }
            try {
                val main = if (needMain) LlmClient.translate(config, tweet.text) else ""
                val quote = if (needQuote) LlmClient.translate(config, quoteText) else ""
                val parent = if (needParent) LlmClient.translate(config, parentText) else ""
                update(id) {
                    it.copy(
                        tweet = tweet, needMain = needMain, needQuote = needQuote, needParent = needParent,
                        trMain = main, trQuote = quote, trParent = parent,
                        status = ItemStatus.TRANSLATED,
                    )
                }
            } catch (e: AppException) {
                val firstLine = e.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(100)
                update(id) {
                    it.copy(
                        tweet = tweet, needMain = needMain, needQuote = needQuote, needParent = needParent,
                        status = ItemStatus.NEEDS_MANUAL,
                        message = "ترجمهٔ خودکار انجام نشد: $firstLine",
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            update(id) { it.copy(status = ItemStatus.ERROR, message = e.message?.lineSequence()?.firstOrNull()) }
        } catch (e: Exception) {
            update(id) { it.copy(status = ItemStatus.ERROR, message = "خطای غیرمنتظره: ${e.javaClass.simpleName}") }
        }
    }

    // ---- persistence ----

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            saveLock.withLock {
                // Always write the latest state, so out-of-order saves cannot restore an old one.
                runCatching { store.save(QueueFile(nextSeq, _items.value)) }
            }
        }
    }
}
