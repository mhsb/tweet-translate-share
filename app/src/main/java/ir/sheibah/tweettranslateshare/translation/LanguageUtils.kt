package ir.sheibah.tweettranslateshare.translation

object LanguageUtils {

    /** Letters that appear in Persian but not in standard Arabic (پ چ ژ گ ک ی). */
    private val PERSIAN_MARKS = setOf('پ', 'چ', 'ژ', 'گ', 'ک', 'ی')

    /**
     * Heuristic: the text counts as Persian when it has Persian-only letters and very few
     * Latin letters. Arabic tweets (which use ي and ك) are still translated.
     */
    fun isMostlyPersian(text: String): Boolean {
        var persianMarks = 0
        var latin = 0
        for (c in text) {
            when {
                c in PERSIAN_MARKS -> persianMarks++
                c in 'a'..'z' || c in 'A'..'Z' -> latin++
            }
        }
        return persianMarks >= 2 && latin <= persianMarks
    }
}
