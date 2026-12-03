package com.hzu.campus.data

import kotlinx.serialization.json.*

/** Display-only conversion. Unknown values must never become a zero balance. */
object InfoCardData {
    data class Card(val title: String, val value: String, val detail: String)
    fun snapshot(raw: String?, owner: String?): Pair<String, Long>? = runCatching {
        if (raw == null || owner == null) return null
        val snapshot = Json.parseToJsonElement(raw).jsonObject
        if (snapshot["owner"]?.jsonPrimitive?.content != owner) return null
        snapshot.getValue("data").toString() to snapshot.getValue("at").jsonPrimitive.long
    }.getOrNull()
    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun balance(kind: String, raw: String?): Card? = runCatching {
        val data = Json.parseToJsonElement(raw ?: return null).jsonObject
        if (kind == "wallet") {
            val amount = data.text("wallet").toBigDecimalOrNull() ?: return null
            Card("趣智钱包", "¥${amount.toPlainString()}", "钱包余额")
        } else {
            if ((data["needRoom"] as? JsonPrimitive)?.booleanOrNull == true) return null
            val meters = (data["items"] as? JsonArray).orEmpty().mapNotNull { element ->
                val meter = element as? JsonObject ?: return@mapNotNull null
                val value = meter.text("surplus").toBigDecimalOrNull() ?: return@mapNotNull null
                val unit = when (meter.text("mdtype")) { "10404" -> "度"; "11202" -> "吨"; else -> "" }
                "${meter.text("name").ifBlank { "余量" }} ${value.toPlainString()} $unit".trim()
            }
            if (meters.isEmpty()) return null
            Card("宿舍水电", meters.first(), listOf(data.text("roomName"), meters.drop(1).joinToString(" · "))
                .filter { it.isNotBlank() }.joinToString("\n"))
        }
    }.getOrNull()
}
