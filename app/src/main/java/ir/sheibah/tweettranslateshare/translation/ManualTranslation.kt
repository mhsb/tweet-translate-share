package ir.sheibah.tweettranslateshare.translation

import ir.sheibah.tweettranslateshare.config.DEFAULT_PROMPT
import ir.sheibah.tweettranslateshare.data.TweetData

/**
 * Manual translation mode (no API key): builds a ready-to-paste prompt for any chat AI and
 * parses the answer the user pastes back.
 *
 * Answer format the prompt asks for:
 *
 *     [[TWEET]]
 *     <Persian translation of the tweet>
 *     [[QUOTE]]
 *     <Persian translation of the quoted tweet>
 *
 * Only the sections that really need translation are requested (Persian text is kept as-is).
 */
object ManualTranslation {

    /** Appears in every prompt; used to recognise the prompt itself on the clipboard. */
    const val SENTINEL = "Reply in exactly this format"

    private val MARKER = Regex("""\[\[\s*(TWEET|QUOTE)\s*]]""", RegexOption.IGNORE_CASE)

    /** [main] / [quote] are null for sections that were not requested. */
    data class Parsed(val main: String?, val quote: String?)

    fun buildPrompt(instruction: String, tweet: TweetData, needMain: Boolean, needQuote: Boolean): String {
        val quote = tweet.quote
        val sb = StringBuilder()
        sb.append(instruction.ifBlank { DEFAULT_PROMPT }.trim()).append("\n\n")
        sb.append("$SENTINEL, with nothing before or after it (no greeting, no explanation, no notes). ")
        sb.append("Keep the marker lines exactly as written:\n\n")
        if (needMain) sb.append("[[TWEET]]\n<Persian translation of the tweet>\n")
        if (needQuote) sb.append("[[QUOTE]]\n<Persian translation of the quoted tweet>\n")
        if (needMain) {
            sb.append("\n--- TWEET (by @${tweet.handle}) ---\n").append(tweet.text.trim()).append('\n')
        }
        if (needQuote && quote != null) {
            sb.append("\n--- QUOTED TWEET (by @${quote.handle}) ---\n").append(quote.text.trim()).append('\n')
        }
        return sb.toString().trim()
    }

    /** Human-readable list of the markers that must be present, e.g. "[[TWEET]] و [[QUOTE]]". */
    fun expectedMarkers(needMain: Boolean, needQuote: Boolean): String =
        listOfNotNull(
            "[[TWEET]]".takeIf { needMain },
            "[[QUOTE]]".takeIf { needQuote },
        ).joinToString(" و ")

    /**
     * Returns null when the text does not match what was asked for.
     * [allowUnmarked]: when exactly one section is expected, accept a plain answer without markers
     * (used only for an explicit paste, never for automatic clipboard pickup).
     */
    fun parse(raw: String, needMain: Boolean, needQuote: Boolean, allowUnmarked: Boolean): Parsed? {
        if (!needMain && !needQuote) return null
        if (raw.contains(SENTINEL)) return null // that is the prompt, not an answer

        val cleaned = raw.lineSequence()
            .filterNot { it.trimStart().startsWith("```") }
            .joinToString("\n")
        val matches = MARKER.findAll(cleaned).toList()

        if (matches.isEmpty()) {
            if (!allowUnmarked || needMain == needQuote) return null
            val text = clean(cleaned)
            if (text.isEmpty()) return null
            return if (needMain) Parsed(text, null) else Parsed(null, text)
        }

        var main: String? = null
        var quote: String? = null
        for ((i, m) in matches.withIndex()) {
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else cleaned.length
            val body = clean(cleaned.substring(m.range.last + 1, end))
            if (body.isEmpty()) continue
            if (m.groupValues[1].equals("TWEET", ignoreCase = true)) {
                if (main == null) main = body
            } else {
                if (quote == null) quote = body
            }
        }
        if (needMain && main == null) return null
        if (needQuote && quote == null) return null
        return Parsed(if (needMain) main else null, if (needQuote) quote else null)
    }

    /** Trims whitespace and stray markdown emphasis/backticks left around a marker line. */
    private fun clean(s: String): String = s.trim().trim('*', '`').trim()
}
