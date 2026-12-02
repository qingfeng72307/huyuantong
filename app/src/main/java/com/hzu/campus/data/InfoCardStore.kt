package com.hzu.campus.data

import android.content.Context
import kotlinx.serialization.json.*
import java.security.MessageDigest

object InfoCardStore {
    val kinds = listOf("course", "utilities", "wallet")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("info_cards", Context.MODE_PRIVATE)
    fun kind(ctx: Context, id: Int): String? = prefs(ctx).getString(id.toString(), null)?.takeIf { it in kinds }
    fun save(ctx: Context, id: Int, kind: String) { require(kind in kinds); prefs(ctx).edit().putString(id.toString(), kind).apply() }
    fun delete(ctx: Context, ids: IntArray) { val edit = prefs(ctx).edit(); ids.forEach { edit.remove(it.toString()) }; edit.apply() }
    fun restore(ctx: Context, old: IntArray, new: IntArray) {
        val values = old.map { kind(ctx, it) }
        delete(ctx, old)
        new.zip(values).forEach { (id, value) -> if (value != null) save(ctx, id, value) }
    }
    fun owner(kind: String): String? {
        val source = when (kind) {
            "wallet" -> if (CredStore.isQzBound()) "qz|${CredStore.qzPhone}|${CredStore.qzSession}" else return null
            "utilities" -> if (CredStore.isYxyBound() || CredStore.isYxyLoginBound())
                "yxy|${CredStore.yxyYmId}|${CredStore.yxyCookie}|${CredStore.yxyRoom}" else return null
            else -> return null
        }
        return MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    fun publish(kind: String, expectedOwner: String?, data: String) {
        if (expectedOwner == null || expectedOwner != owner(kind)) return
        val snapshot = buildJsonObject {
            put("owner", expectedOwner); put("data", Json.parseToJsonElement(data)); put("at", System.currentTimeMillis())
        }
        CredStore.raw.edit().putString(snapshotKey(kind), snapshot.toString()).apply()
    }
    private fun snapshotKey(kind: String) = if (kind == "wallet") "qz_widget_snapshot" else "yxy_widget_snapshot"

    fun snapshot(kind: String): Pair<String, Long>? = InfoCardData.snapshot(
        CredStore.raw.getString(snapshotKey(kind), null), owner(kind))
}
