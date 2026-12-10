package ir.sheibah.tweettranslateshare.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Shared HTTP client. No analytics, no backend: only the APIs the user configures. */
object Http {
    const val USER_AGENT = "TweetTranslateShare/1.0"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** Downloads raw bytes, or returns null on any failure (images are optional). */
    suspend fun downloadBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        }.getOrNull()
    }
}

/** Error with a message that is shown to the user as-is (in Persian or raw service text). */
class AppException(message: String, cause: Throwable? = null) : Exception(message, cause)
