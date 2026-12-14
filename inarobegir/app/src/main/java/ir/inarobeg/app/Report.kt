package ir.inarobeg.app

import org.json.JSONArray

enum class RepRange(val label: String, val days: Long?) {
    D30("۳۰ روز", 30), D90("۳ ماه", 90), Y1("۱ سال", 365), ALL("همه", null)
}

data class Bar(val label: String, val amt: Double, val id: String? = null)
data class TopItem(val name: String, val times: Int, val total: Double)
data class Trend(val key: String, val name: String, val points: List<Pair<Long, Double>>)
data class Report(
    val total: Double, val trips: Int, val avg: Double, val distinct: Int,
    val months: List<Bar>, val shelves: List<Bar>, val buyers: List<Bar>,
    val top: List<TopItem>, val trend: List<Trend>,
)

private class Acc(var name: String) {
    val times = HashSet<Long>()
    var total = 0.0
    val points = ArrayList<Pair<Long, Double>>()
}

/** Same arithmetic as the web report, on the bought rows of finished trips. */
fun buildReport(rows: JSONArray): Report {
    val trips = HashSet<Long>()
    val monthAmt = HashMap<Int, Double>()
    val monthName = HashMap<Int, String>()
    val shelfAmt = HashMap<String, Double>()
    val buyerAmt = HashMap<String, Double>()
    val items = HashMap<String, Acc>()
    var total = 0.0

    for (i in 0 until rows.length()) {
        val r = rows.getJSONObject(i)
        val q = r.d("quantity", 1.0).let { if (it == 0.0) 1.0 else it }
        val price = r.d("unit_price")
        val amt = Math.round(q * price).toDouble()
        val whenIso = r.optJSONObject("sessions")?.s("ended_at")
        val sid = r.getLong("session_id")
        total += amt
        trips.add(sid)
        if (whenIso != null) {
            val j = jalaliOf(whenIso)
            if (j != null) {
                val key = j.first * 12 + (j.second - 1)
                monthAmt[key] = (monthAmt[key] ?: 0.0) + amt
                monthName[key] = monthLabel(j.first, j.second)
            }
        }
        val bk = r.s("bought_by") ?: ""
        buyerAmt[bk] = (buyerAmt[bk] ?: 0.0) + amt
        val sk = r.s("shelf") ?: ""
        shelfAmt[sk] = (shelfAmt[sk] ?: 0.0) + amt
        val name = r.getString("name")
        val acc = items.getOrPut(normName(name)) { Acc(name) }
        acc.name = name
        acc.times.add(sid)
        acc.total += amt
        if (whenIso != null && price > 0) {
            val t = epochOf(whenIso)
            if (t != null) acc.points.add(t to price)
        }
    }

    val list = items.map { (k, v) -> Triple(k, v, v.points.sortedBy { it.first }) }
    return Report(
        total = total,
        trips = trips.size,
        avg = if (trips.isEmpty()) 0.0 else total / trips.size,
        distinct = items.size,
        months = monthAmt.entries.sortedByDescending { it.key }.take(12).map { Bar(monthName[it.key] ?: "", it.value) },
        shelves = shelfAmt.entries.sortedByDescending { it.value }.map { Bar(if (it.key.isEmpty()) "بدون قفسه" else it.key, it.value) },
        buyers = buyerAmt.entries.sortedByDescending { it.value }.map { Bar(it.key, it.value, it.key) },
        top = list.sortedWith(compareByDescending<Triple<String, Acc, List<Pair<Long, Double>>>> { it.second.times.size }.thenByDescending { it.second.total })
            .take(10).map { TopItem(it.second.name, it.second.times.size, it.second.total) },
        trend = list.filter { it.third.size >= 2 }.sortedByDescending { it.third.size }
            .map { Trend(it.first, it.second.name, it.third) },
    )
}
