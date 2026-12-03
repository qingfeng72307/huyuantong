package com.hzu.campus.data

import kotlinx.serialization.json.*

/** Parsing and composition shared by widgets, reminders and the bridge. */
object CourseData {
    fun parse(raw: String?): List<TimetableCache.Slot> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "{}").jsonObject["slots"]?.jsonArray }.getOrNull()
            ?: return emptyList()
        return rows.mapNotNull { row -> runCatching {
            val s = row.jsonObject
            fun text(key: String) = s[key]?.jsonPrimitive?.contentOrNull ?: ""
            val start = text("start").toInt(); val end = text("end").toInt()
            val day = text("weekday").toInt()
            require(day in 1..7 && start in 1..12 && end in start..12)
            val name = text("courseName").ifBlank { text("name") }
            require(name.isNotBlank())
            TimetableCache.Slot(name, text("teacher"), text("classroom"), day, start, end,
                s["weeks"]!!.jsonArray.mapNotNull { it.jsonPrimitive.intOrNull }.filter { it in 1..30 }.distinct(), text("note"), text("id").ifBlank { text("courseCode") })
        }.getOrNull() }
    }
    fun official(raw: String?): JsonObject {
        val old = runCatching { Json.parseToJsonElement(raw ?: "{}").jsonObject }.getOrDefault(JsonObject(emptyMap()))
        val rows = (old["slots"] as? JsonArray ?: JsonArray(emptyList())).filter { row ->
            val o = row as? JsonObject ?: return@filter false
            (o["custom"] as? JsonPrimitive)?.booleanOrNull != true
        }
        return JsonObject(old + ("slots" to JsonArray(rows)))
    }
    /** Remove only identifiable legacy custom rows, preserving ambiguous official data. */
    fun migrateOfficial(raw: String?, custom: String): String? {
        if (raw == null) return null
        val old = official(raw)
        if (!old.containsKey("customUpdated")) return old.toString()
        fun signature(row: JsonElement): TimetableCache.Slot? =
            parse(buildJsonObject { put("slots", JsonArray(listOf(row))) }.toString())
                .singleOrNull()?.let { it.copy(id = "", weeks = it.weeks.sorted()) }
        val known = Json.parseToJsonElement(custom).jsonArray.mapNotNull { signature(it) }.toSet()
        val rows = old["slots"]!!.jsonArray.filter { row ->
            val o = row.jsonObject
            o.containsKey("courseCode") || signature(row)?.let { it !in known } != false
        }
        return JsonObject((old - "customUpdated") + ("slots" to JsonArray(rows))).toString()
    }
    fun compose(officialJson: String?, custom: String?): String {
        val old = official(officialJson)
        val extra = runCatching { Json.parseToJsonElement(custom ?: "[]").jsonArray }.getOrDefault(JsonArray(emptyList()))
        return JsonObject(old + ("slots" to JsonArray(old["slots"]!!.jsonArray + extra))).toString()
    }
}
