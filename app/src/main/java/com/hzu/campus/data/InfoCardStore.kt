package com.hzu.campus.data

import android.content.Context
import kotlinx.serialization.json.*
import java.security.MessageDigest

object InfoCardStore {
    val kinds = listOf("course", "utilities", "wallet")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("info_cards", Context.MODE_PRIVATE)
    fun kind(ctx: Context, id: Int): String? = prefs(ctx).getString(id.toString(), null)?.takeIf { it in kinds }
    fun save(ctx: Context, id: Int, kind: String) { require(kind in kinds); prefs(ctx).edit().putString(id.toString(), kind).apply() }
    fun options(ctx: Context, id: Int): InfoCardOptions = InfoCardOptions.decode(prefs(ctx).getString("options_$id", null), kind(ctx, id))
    fun saveOptions(ctx: Context, id: Int, options: InfoCardOptions) {
        save(ctx, id, options.contents.first())
        prefs(ctx).edit().putString("options_$id", options.encode()).apply()
    }
    fun delete(ctx: Context, ids: IntArray) { val edit = prefs(ctx).edit(); ids.forEach { edit.remove(it.toString()).remove("options_$it") }; edit.apply() }
    fun restore(ctx: Context, old: IntArray, new: IntArray) {
        val values = old.map { options(ctx, it) }
        delete(ctx, old)
        new.zip(values).forEach { (id, value) -> saveOptions(ctx, id, value) }
    }
    fun status(kind: String): String? = InfoCardData.snapshot(CredStore.raw.getString("${kind}_widget_status", null), owner(kind))?.first
        ?.let { runCatching { Json.parseToJsonElement(it).jsonPrimitive.content }.getOrNull() }
    fun status(kind: String, expected: String?, value: String) {
        if (expected == null || expected != owner(kind)) return
        CredStore.raw.edit().putString("${kind}_widget_status", buildJsonObject {
            put("owner", expected); put("data", value); put("at", System.currentTimeMillis())
        }.toString()).apply()
    }
    fun owner(kind: String): String? {
        val source = when (kind) {
            "water" -> CredStore.ujingToken?.let { "ujing|$it" } ?: return null
            "wallet" -> if (CredStore.isQzBound()) "qz|${CredStore.qzPhone}|${CredStore.qzSession}" else return null
            "utilities" -> if (CredStore.isYxyBound() || CredStore.isYxyLoginBound())
                "yxy|${CredStore.yxyYmId}|${CredStore.yxyCookie}|${CredStore.yxyRoom}" else return null
            else -> return null
        }
        return MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    fun publish(kind: String, expectedOwner: String?, data: String) {
        if (expectedOwner == null || expectedOwner != owner(kind)) return
        status(kind, expectedOwner, "ok")
        val snapshot = buildJsonObject {
            put("owner", expectedOwner); put("data", Json.parseToJsonElement(data)); put("at", System.currentTimeMillis())
        }
        CredStore.raw.edit().putString(snapshotKey(kind), snapshot.toString()).apply()
        com.hzu.campus.ui.BalanceAlerts.onReading(kind, expectedOwner, data)
    }
    private fun snapshotKey(kind: String) = if (kind == "wallet") "qz_widget_snapshot" else "yxy_widget_snapshot"

    fun snapshot(kind: String): Pair<String, Long>? = InfoCardData.snapshot(
        CredStore.raw.getString(snapshotKey(kind), null), owner(kind))
}
