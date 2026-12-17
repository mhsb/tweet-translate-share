package ir.inarobeg.app

import org.json.JSONObject

data class User(val id: String, val email: String, val name: String)
data class ListInfo(val id: Long, val name: String, val ownerId: String)
data class Item(
    val id: Long, val name: String, val price: Double, val qty: Double,
    val checked: Boolean, val inList: Boolean, val sort: Double,
    val shelf: String?, val checkedBy: String?, val addedBy: String?,
)
data class Shelf(val id: Long, val name: String, val sort: Double, val hidden: Boolean)
data class Member(val id: String, val email: String, val role: String, val name: String)
data class Msg(val id: Long, val userId: String, val body: String, val at: String)
data class Trip(val id: Long, val endedAt: String, val total: Double, val bought: Int, val skipped: Int)
data class TripItem(
    val itemId: Long?, val name: String, val shelf: String?, val qty: Double,
    val price: Double, val bought: Boolean,
)

data class AdminUser(
    val id: String, val email: String, val name: String, val createdAt: String?, val lastActive: String?,
    val owned: Int, val member: Int, val admin: Boolean, val blocked: Boolean,
)

fun JSONObject.flag(k: String): Boolean = when (val v = opt(k)) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    is String -> v == "1" || v == "true"
    else -> false
}

fun parseAdminUser(o: JSONObject) = AdminUser(
    o.getString("id"), o.getString("email"), o.s("name").orEmpty(), o.s("created_at"), o.s("last_active"),
    o.optInt("lists_owned"), o.optInt("lists_member"), o.flag("is_admin"), o.flag("blocked"),
)

fun JSONObject.s(k: String): String? = if (isNull(k)) null else getString(k)
fun JSONObject.d(k: String, def: Double = 0.0): Double = if (isNull(k)) def else optDouble(k, def)
fun JSONObject.b(k: String): Boolean = optBoolean(k, false)

fun parseUser(o: JSONObject): User {
    val email = o.getString("email")
    val meta = o.optJSONObject("user_metadata")
    val name = meta?.s("display_name")?.trim().orEmpty()
    return User(o.getString("id"), email, if (name.isNotEmpty()) name else email.substringBefore('@'))
}

fun parseList(o: JSONObject) = ListInfo(o.getLong("id"), o.getString("name"), o.getString("owner_id"))

fun parseItem(o: JSONObject) = Item(
    o.getLong("id"), o.getString("name"), o.d("last_price"), o.d("quantity", 1.0),
    o.b("is_checked"), o.b("in_list"), o.d("sort_order"), o.s("shelf"),
    o.s("checked_by"), o.s("added_by"),
)

fun parseShelf(o: JSONObject) = Shelf(o.getLong("id"), o.getString("name"), o.d("sort_order"), o.b("hidden"))

fun parseMember(o: JSONObject) =
    Member(o.getString("member_id"), o.s("member_email") ?: "", o.s("member_role") ?: "editor", o.s("member_name") ?: "")

fun parseMsg(o: JSONObject) = Msg(o.getLong("id"), o.getString("user_id"), o.getString("body"), o.getString("created_at"))

fun parseTrip(o: JSONObject) = Trip(
    o.getLong("id"), o.getString("ended_at"), o.d("total_spent"),
    o.optInt("bought_count"), o.optInt("skipped_count"),
)

fun parseTripItem(o: JSONObject) = TripItem(
    if (o.isNull("item_id")) null else o.getLong("item_id"),
    o.getString("name"), o.s("shelf"), o.d("quantity", 1.0), o.d("unit_price"), o.b("bought"),
)

data class PricePoint(val itemId: Long, val price: Double, val at: String)
data class PriceTrend(val up: Boolean, val pct: Int)

fun parsePricePoint(o: JSONObject) = PricePoint(o.getLong("item_id"), o.d("price"), o.getString("recorded_at"))
