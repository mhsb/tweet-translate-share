package ir.sheibah.tweettranslateshare.queue

import ir.sheibah.tweettranslateshare.data.TweetData
import kotlinx.serialization.Serializable

@Serializable
enum class ItemStatus {
    /** Waiting for the background worker. */
    PENDING,

    /** Being fetched / translated right now. */
    PROCESSING,

    /** Ready to send to Eitaa. */
    TRANSLATED,

    /** Automatic translation is not possible (no key / key failed): waits for manual translation. */
    NEEDS_MANUAL,

    /** The tweet could not be fetched (network, deleted tweet...). */
    ERROR,
}

@Serializable
enum class Bucket { QUEUE, ARCHIVE }

/** One shared tweet in the reading queue. Everything needed to send it later is stored here. */
@Serializable
data class QueueItem(
    val id: String,
    /** Short stable number used as "id" in the JSON exchanged with the AI for batch translation. */
    val seq: Int,
    /** The text that was shared (contains the tweet link). */
    val input: String,
    val tweetId: String,
    val addedAt: Long,
    val status: ItemStatus = ItemStatus.PENDING,
    val bucket: Bucket = Bucket.QUEUE,
    val tweet: TweetData? = null,
    /** Which parts are not Persian and therefore need a translation. */
    val needMain: Boolean = false,
    val needQuote: Boolean = false,
    val needParent: Boolean = false,
    val trMain: String = "",
    val trQuote: String = "",
    val trParent: String = "",
    /** The author names in Persian script, as returned by the AI (empty = use the original name). */
    val trAuthor: String = "",
    val trParentAuthor: String = "",
    /** Error or reason text shown on the card. */
    val message: String? = null,
    /** Set when the user pressed share for this item. */
    val sentAt: Long? = null,
)

@Serializable
data class QueueFile(
    val nextSeq: Int = 1,
    val items: List<QueueItem> = emptyList(),
)
