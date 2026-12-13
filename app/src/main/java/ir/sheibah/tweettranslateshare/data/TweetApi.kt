package ir.sheibah.tweettranslateshare.data

import ir.sheibah.tweettranslateshare.net.AppException
import ir.sheibah.tweettranslateshare.net.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request

object TweetApi {
    /** Single place to swap the tweet-data mirror. */
    const val API_BASE = "https://api.fxtwitter.com"

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val TWEET_URL = Regex(
        """https?://(?:www\.|mobile\.)?(?:x|twitter)\.com/[^/\s]+/status(?:es)?/(\d+)""",
        RegexOption.IGNORE_CASE,
    )

    /** Extracts the numeric tweet id from shared text (URL may have query params or surrounding text). */
    fun extractTweetId(input: String): String? =
        TWEET_URL.find(input)?.groupValues?.getOrNull(1)

    /** Fetches a tweet; for a reply, also the tweet it replies to (a failure there is not fatal). */
    suspend fun fetchTweet(id: String): TweetData {
        val raw = fetchRaw(id)
        val tweet = raw.toDomain(allowQuote = true)
        val parentId = tweet.replyToId ?: return tweet
        val parent = try {
            fetchRaw(parentId).toDomain(allowQuote = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return tweet.copy(parent = parent)
    }

    private suspend fun fetchRaw(id: String): FxTweet = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$API_BASE/status/$id")
            .header("User-Agent", Http.USER_AGENT)
            .build()

        Http.client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AppException("دریافت توییت ناموفق بود (HTTP ${response.code}).")
            }
            val parsed = try {
                json.decodeFromString(FxResponse.serializer(), body)
            } catch (e: Exception) {
                throw AppException("پاسخ سرویس توییت قابل خواندن نیست.", e)
            }
            parsed.tweet ?: throw AppException("توییت پیدا نشد (کد ${parsed.code}): ${parsed.message}")
        }
    }

    private fun JsonElement?.prim(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonElement?.long(): Long? = prim()?.toDoubleOrNull()?.toLong()

    private fun FxTweet.toDomain(allowQuote: Boolean): TweetData {
        var replyHandle: String? = null
        var replyId: String? = replying_to_status.prim()
        when (val r = replying_to) {
            is JsonPrimitive -> replyHandle = r.contentOrNull?.takeIf { it.isNotBlank() }
            is JsonObject -> {
                replyHandle = r["screen_name"].prim()
                if (replyId == null) replyId = r["post"].prim() ?: r["status"].prim() ?: r["id"].prim()
            }
            else -> Unit
        }
        val v = author?.verification
        val isVerified = (v as? JsonPrimitive)?.booleanOrNull == true ||
            ((v as? JsonObject)?.get("verified") as? JsonPrimitive)?.booleanOrNull == true ||
            (author?.verified as? JsonPrimitive)?.booleanOrNull == true

        return TweetData(
            id = id,
            url = url,
            authorName = author?.name.orEmpty(),
            handle = author?.screen_name.orEmpty(),
            avatarUrl = author?.avatar_url?.takeIf { it.isNotBlank() },
            text = text,
            createdAt = created_at,
            photoUrls = media?.photos.orEmpty().map { it.url }.filter { it.isNotBlank() },
            videoThumbUrl = media?.videos.orEmpty()
                .mapNotNull { it.thumbnail_url?.takeIf { url -> url.isNotBlank() } }
                .firstOrNull(),
            quote = if (allowQuote) quote?.toDomain(allowQuote = false) else null,
            verified = isVerified,
            replies = replies.long(),
            reposts = retweets.long(),
            likes = likes.long(),
            views = views.long(),
            bookmarks = bookmarks.long(),
            replyToHandle = replyHandle,
            replyToId = replyId,
        )
    }
}
