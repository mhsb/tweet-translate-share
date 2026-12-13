package ir.sheibah.tweettranslateshare.queue

import ir.sheibah.tweettranslateshare.config.DEFAULT_PROMPT
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Manual translation of many queued tweets at once.
 *
 * The prompt carries all tweets as one JSON array and asks the AI to translate every item
 * independently and to answer with a JSON array in the same shape. The answer is read back by the
 * "id" of each item (the item's [QueueItem.seq]).
 */
object BatchTranslation {

    /** Appears in every prompt; used to recognise the prompt itself on the clipboard. */
    const val SENTINEL = "Reply with exactly one JSON array"

    /** Translated parts of one item; null = the AI did not return that part. */
    data class Entry(
        val tweet: String?,
        val quote: String?,
        val parent: String? = null,
        val author: String? = null,
        val parentAuthor: String? = null,
    )

    fun buildPrompt(instruction: String, items: List<QueueItem>): String {
        val lines = items.map { item ->
            buildJsonObject {
                put("id", item.seq)
                item.tweet?.let { t ->
                    put("author", if (t.authorName.isNotBlank()) "${t.authorName} (@${t.handle})" else "@${t.handle}")
                }
                if (item.needParent) {
                    val p = item.tweet?.parent
                    put("replying_to_author", p?.let { if (it.authorName.isNotBlank()) "${it.authorName} (@${it.handle})" else "@${it.handle}" }.orEmpty())
                    put("parent", p?.text.orEmpty())
                }
                if (item.needMain) put("tweet", item.tweet?.text.orEmpty())
                if (item.needQuote) put("quote", item.tweet?.quote?.text.orEmpty())
            }.toString()
        }
        val input = lines.joinToString(separator = ",\n", prefix = "[\n", postfix = "\n]")

        return buildString {
            append(instruction.ifBlank { DEFAULT_PROMPT }.trim())
            append("\n\n")
            append("TASK: the JSON array below contains ${items.size} tweets that have nothing to do with each other. ")
            append("Translate every item into Persian.\n\n")
            append("Rules:\n")
            append("1. Every item is completely independent. Translate each one on its own, as if it were the only ")
            append("tweet you were given. Do not let the meaning, topic, tone or context of any other item influence ")
            append("how you translate it. Never merge, combine, summarize, skip, reorder or cross-reference items.\n")
            append("2. Keep each \"id\" exactly as given and return exactly one object for every input item, ")
            append("even if the tweet is very short.\n")
            append("3. \"author\" is the display name of the tweet's author and \"replying_to_author\" the display name of the author of the parent tweet. ")
            append("Return \"author\" (and \"replying_to_author\" when present) as that name written in Persian script (transliteration), ")
            append("without the @handle. ")
            append("\"parent\" (present only on some items) is the text of the tweet that this item replies to; \"tweet\" is the reply itself. ")
            append("\"tweet\" is the text of a tweet. \"quote\" (present only on some items) is the text of a ")
            append("different tweet that it quotes. Translate each field that is present and keep its key; ")
            append("do not add a \"quote\" key to an item that has none.\n")
            append("4. The translation instructions at the top apply to every text (mentions, hashtags, URLs, names, ")
            append("line breaks). The output format below overrides any other output instruction.\n\n")
            append("$SENTINEL and nothing else: no explanation, no markdown fences, no comments. Use this shape:\n")
            append("[{\"id\": 1, \"author\": \"<name in Persian script>\", \"replying_to_author\": \"<only if the input item has one>\", \"parent\": \"<only if the input item has a parent>\", \"tweet\": \"<Persian translation>\", \"quote\": \"<only if the input item has a quote>\"}]\n")
            append("The JSON must be valid (escape double quotes and line breaks inside strings).\n\n")
            append("INPUT:\n")
            append(input)
        }
    }

    /**
     * Reads the AI's answer. Returns the entries by id, or null when no JSON with ids can be found.
     * Tolerates markdown fences, text around the JSON, a wrapper object (`{"translations": [...]}`)
     * and an object keyed by id.
     */
    fun parse(raw: String): Map<Int, Entry>? {
        if (raw.contains(SENTINEL)) return null // that is the prompt, not an answer

        val cleaned = raw.lineSequence()
            .filterNot { it.trimStart().startsWith("```") }
            .joinToString("\n")
        val element = findJson(cleaned) ?: return null

        val array: JsonArray? = when (element) {
            is JsonArray -> element
            is JsonObject -> listOf("translations", "items", "results", "data")
                .firstNotNullOfOrNull { key -> element[key] as? JsonArray }
            else -> null
        }

        val result = mutableMapOf<Int, Entry>()
        if (array != null) {
            for (el in array) {
                val obj = el as? JsonObject ?: continue
                val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() ?: continue
                result[id] = entryOf(obj)
            }
        } else if (element is JsonObject) {
            for ((key, value) in element) {
                val id = key.trim().toIntOrNull() ?: continue
                val obj = value as? JsonObject ?: continue
                result[id] = entryOf(obj)
            }
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun entryOf(obj: JsonObject): Entry = Entry(
        tweet = (obj["tweet"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
        quote = (obj["quote"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
        parent = (obj["parent"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
        author = (obj["author"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
        parentAuthor = (obj["replying_to_author"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
    )

    private fun findJson(text: String): JsonElement? {
        for ((open, close) in listOf('[' to ']', '{' to '}')) {
            val start = text.indexOf(open)
            val end = text.lastIndexOf(close)
            if (start in 0 until end) {
                try {
                    return Json.parseToJsonElement(text.substring(start, end + 1))
                } catch (_: Exception) {
                    // try the next bracket type
                }
            }
        }
        return null
    }
}
