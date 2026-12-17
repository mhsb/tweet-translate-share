package ir.inarobeg.app

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Same matching rule as the web app: Arabic letters unified, ZWNJ -> space, case-folded. */
fun normName(s: String): String =
    s.trim().replace('ي', 'ی').replace('ك', 'ک').replace('‌', ' ')
        .replace(Regex("\\s+"), " ").trim().lowercase()

fun toAsciiDigits(s: String): String {
    val sb = StringBuilder()
    for (c in s) {
        when (c) {
            in '۰'..'۹' -> sb.append('0' + (c - '۰'))
            in '٠'..'٩' -> sb.append('0' + (c - '٠'))
            else -> sb.append(c)
        }
    }
    return sb.toString()
}

fun parseNum(s: String?): Double? {
    if (s == null) return null
    val t = toAsciiDigits(s).replace("٬", "").replace("،", "").replace(",", "")
        .replace(" ", "").replace('٫', '.')
    if (t.isEmpty()) return null
    val v = t.toDoubleOrNull() ?: return null
    return if (v.isFinite()) v else null
}

fun faDigits(s: String): String {
    val sb = StringBuilder()
    for (c in s) sb.append(if (c in '0'..'9') '۰' + (c - '0') else c)
    return sb.toString()
}

fun fmtNum(d: Double): String {
    val neg = d < 0
    val r = Math.round(abs(d) * 1000) / 1000.0
    val whole = r.toLong()
    val frac = r - whole
    var out = whole.toString().reversed().chunked(3).joinToString("٬").reversed()
    if (frac > 0.0005) {
        out += "٫" + String.format(Locale.US, "%.3f", frac).substring(2).trimEnd('0')
    }
    return faDigits((if (neg) "-" else "") + out)
}

fun money(d: Double) = fmtNum(d) + " تومان"

/** Plain editable text for a number (no grouping), e.g. 12500 or 1.5 */
fun plainNum(d: Double): String {
    if (d == Math.floor(d) && abs(d) < 1e15) return d.toLong().toString()
    return String.format(Locale.US, "%.3f", d).trimEnd('0').trimEnd('.')
}

private val MONTHS = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
)

private fun toJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
    val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
    val gy2 = if (gm > 2) gy + 1 else gy
    var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
    var jy = -1595 + 33 * (days / 12053)
    days %= 12053
    jy += 4 * (days / 1461)
    days %= 1461
    if (days > 365) {
        jy += (days - 1) / 365
        days = (days - 1) % 365
    }
    val jm: Int
    val jd: Int
    if (days < 186) {
        jm = 1 + days / 31
        jd = 1 + days % 31
    } else {
        jm = 7 + (days - 186) / 30
        jd = 1 + (days - 186) % 30
    }
    return Triple(jy, jm, jd)
}

private val TEHRAN = ZoneId.of("Asia/Tehran")

fun jalaliOf(iso: String): Triple<Int, Int, Int>? = try {
    val z = Instant.parse(iso).atZone(TEHRAN)
    toJalali(z.year, z.monthValue, z.dayOfMonth)
} catch (e: Exception) {
    null
}

fun monthLabel(jy: Int, jm: Int): String = faDigits("${MONTHS[jm - 1]} $jy")

fun fmtDay(iso: String): String {
    val j = jalaliOf(iso) ?: return iso
    return faDigits("${j.third} ${MONTHS[j.second - 1]} ${j.first}")
}

fun epochOf(iso: String): Long? = try {
    Instant.parse(iso).toEpochMilli()
} catch (e: Exception) {
    null
}

fun fmtDate(iso: String): String = try {
    val z = Instant.parse(iso).atZone(TEHRAN)
    val (jy, jm, jd) = toJalali(z.year, z.monthValue, z.dayOfMonth)
    faDigits("$jd ${MONTHS[jm - 1]} $jy، " + String.format(Locale.US, "%02d:%02d", z.hour, z.minute))
} catch (e: Exception) {
    iso
}

fun fmtTime(iso: String): String = try {
    val z = Instant.parse(iso).atZone(TEHRAN)
    faDigits(String.format(Locale.US, "%02d:%02d", z.hour, z.minute))
} catch (e: Exception) {
    ""
}

private val ISO_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
fun nowIso(): String = ISO_FMT.format(Instant.now())
fun isoDaysAgo(days: Long): String = ISO_FMT.format(Instant.now().minusSeconds(days * 86400))

private val SHELF_GUESS: Map<String, List<String>> = mapOf(
    "لبنیات" to listOf("شیر", "ماست", "پنیر", "کره", "خامه", "دوغ", "کشک", "بستنی", "سرشیر", "کفیر"),
    "میوه و سبزی" to listOf("سیب", "موز", "پرتقال", "نارنگی", "خیار", "گوجه", "سیب زمینی", "پیاز", "هویج", "کاهو", "لیمو", "سبزی", "هندوانه", "خربزه", "انگور", "توت فرنگی", "کدو", "بادمجان", "فلفل", "سیر", "قارچ", "کلم"),
    "گوشت و پروتئین" to listOf("مرغ", "گوشت", "ماهی", "تخم مرغ", "سوسیس", "کالباس", "ژامبون", "میگو", "همبرگر", "کتلت"),
    "نان و غلات" to listOf("نان", "برنج", "آرد", "ماکارونی", "رشته", "عدس", "لوبیا", "نخود", "لپه", "ماش", "بلغور"),
    "روغن و چاشنی" to listOf("روغن", "سرکه", "نمک", "شکر", "قند", "رب", "زردچوبه", "ادویه", "سس", "مایونز", "عسل"),
    "کنسرو و کالای بسته" to listOf("کنسرو", "تن ماهی", "کمپوت"),
    "نوشیدنی" to listOf("نوشابه", "آب معدنی", "چای", "قهوه", "آبمیوه", "دلستر", "نسکافه", "شربت"),
    "تنقلات و شیرینی" to listOf("چیپس", "پفک", "شکلات", "بیسکویت", "آدامس", "کیک", "شیرینی", "آجیل", "پسته"),
    "شوینده" to listOf("مایع ظرفشویی", "پودر لباسشویی", "پودر", "شوینده", "سفیدکننده", "وایتکس", "مایع دستشویی", "نرم کننده", "اسکاچ", "جرم گیر"),
    "بهداشتی" to listOf("شامپو", "صابون", "خمیر دندان", "مسواک", "دستمال", "دستمال کاغذی", "نوار بهداشتی", "لوسیون", "ضد عرق"),
    "لوازم خانه" to listOf("کیسه زباله", "فویل", "سلفون", "باتری", "لامپ"),
)

/** Suggest one of the list's own (visible) shelves from keywords; null when nothing fits. */
fun guessShelf(name: String, shelves: List<Shelf>): String? {
    val n = " " + normName(name) + " "
    var best: String? = null
    var bestLen = 0
    for ((shelfName, words) in SHELF_GUESS) {
        val target = shelves.firstOrNull { !it.hidden && normName(it.name) == normName(shelfName) } ?: continue
        for (w in words) {
            val k = normName(w)
            if (k.length > bestLen && n.contains(" $k ")) {
                best = target.name
                bestLen = k.length
            }
        }
    }
    return best
}

/** Shelf groups for the shopping screen: known shelves in order, other names, then "no shelf". */
fun groupItems(items: List<Item>, shelves: List<Shelf>): List<Pair<String, List<Item>>> {
    val order = shelves.sortedWith(compareBy<Shelf> { it.sort }.thenBy { it.name }).map { it.name }
    val byShelf = items.groupBy { it.shelf?.trim().orEmpty() }
    val out = ArrayList<Pair<String, List<Item>>>()
    val cmp = compareBy<Item> { it.sort }.thenBy { it.name }
    for (n in order) byShelf[n]?.let { out.add(n to it.sortedWith(cmp)) }
    for ((k, v) in byShelf) if (k.isNotEmpty() && k !in order) out.add(k to v.sortedWith(cmp))
    byShelf[""]?.let { out.add("سایر" to it.sortedWith(cmp)) }
    return out
}


/** "شیر ۲" / "شیر x2" -> name + quantity. Only a trailing number counts. */
fun splitQty(raw: String): Pair<String, Double>? {
    val m = Regex("^(.*\\S)\\s+[×xX*]?\\s*([0-9۰-۹٠-٩]+(?:[.٫][0-9۰-۹٠-٩]+)?)$").find(raw.trim()) ?: return null
    val q = parseNum(m.groupValues[2]) ?: return null
    return if (q > 0 && q <= 999) m.groupValues[1].trim() to Math.round(q * 1000) / 1000.0 else null
}

/** Pulls the reset token out of a pasted link, or accepts the bare token. */
fun extractRecoveryToken(s: String): String? {
    Regex("token=([A-Za-z0-9_-]{16,128})").find(s)?.let { return it.groupValues[1] }
    val t = s.trim()
    return if (Regex("^[A-Za-z0-9_-]{16,128}$").matches(t)) t else null
}
