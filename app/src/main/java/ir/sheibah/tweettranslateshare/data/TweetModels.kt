package ir.sheibah.tweettranslateshare.data

import kotlinx.serialization.Serializable

// ---- Raw fxtwitter API shapes (https://api.fxtwitter.com/status/<id>) ----

@Serializable
data class FxResponse(
    val code: Int = 0,
    val message: String = "",
    val tweet: FxTweet? = null,
)

@Serializable
data class FxTweet(
    val id: String = "",
    val url: String = "",
    val text: String = "",
    val created_at: String = "",
    val lang: String? = null,
    val author: FxAuthor? = null,
    val media: FxMedia? = null,
    val quote: FxTweet? = null,
)

@Serializable
data class FxAuthor(
    val name: String = "",
    val screen_name: String = "",
    val avatar_url: String? = null,
)

@Serializable
data class FxMedia(
    val photos: List<FxPhoto> = emptyList(),
    val videos: List<FxVideo> = emptyList(),
)

@Serializable
data class FxPhoto(val url: String = "")

@Serializable
data class FxVideo(val thumbnail_url: String? = null)

// ---- Domain model used by the rest of the app ----

@Serializable
data class TweetData(
    val id: String,
    val url: String,
    val authorName: String,
    val handle: String,
    val avatarUrl: String?,
    val text: String,
    val createdAt: String,
    /** Photo URLs of the tweet itself (quote tweets' media is not included). */
    val photoUrls: List<String>,
    /** Thumbnail of a video tweet. Only the thumbnail is used, never the video. */
    val videoThumbUrl: String?,
    val quote: TweetData?,
)
