package com.hzu.campus.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.*
import com.hzu.campus.data.*
import com.hzu.campus.net.*
import kotlinx.serialization.json.*
import java.util.concurrent.TimeUnit

/** Background reads require an opted-in widget or balance alert and an existing session. */
class InfoCardRefreshWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val requested = ids(applicationContext).flatMap { InfoCardStore.options(applicationContext, it).services() }.filter { it != "course" }.toSet() + BalanceAlerts.enabledKinds()
        requested.forEach { kind ->
            if (isStopped) return Result.success()
            val owner = InfoCardStore.owner(kind) ?: return@forEach
            if (InfoCardStore.status(kind) == "auth") return@forEach
            try {
                val data = if (kind == "wallet") {
                    val client = QzClient()
                    if (!client.restoreSession(CredStore.qzSession ?: "")) {
                        InfoCardStore.status(kind, owner, "auth"); return@forEach
                    }
                    buildJsonObject { put("wallet", client.wallet().money) }
                } else {
                    val client = YxyClient()
                    val cookie = CredStore.yxyCookie
                    if (cookie.isNullOrBlank()) {
                        InfoCardStore.status(kind, owner, "auth"); return@forEach
                    }
                    client.setShiroJid(cookie)
                    val room = CredStore.yxyRoom?.let { raw ->
                        val r = Json.parseToJsonElement(raw).jsonObject
                        fun text(k: String) = r[k]?.jsonPrimitive?.contentOrNull.orEmpty()
                        YxyClient.Room(text("areaId"), text("buildingCode"), text("floorCode"), text("roomCode"), text("label"), text("schoolName"))
                    } ?: client.fetchRooms().firstOrNull()
                    if (room == null) { InfoCardStore.status(kind, owner, "room"); return@forEach }
                    val balance = client.fetchBalance(room)
                    buildJsonObject {
                        put("roomName", balance.roomName)
                        put("total", balance.totalSurplus)
                        put("items", JsonArray(balance.items.map { item -> buildJsonObject {
                            put("name", item.name); put("mdtype", item.mdtype); put("surplus", item.surplus)
                        } }))
                    }
                }
                if (InfoCardData.balance(kind, data.toString()) == null && InfoCardData.lowBalance(kind, data) == null) {
                    InfoCardStore.status(kind, owner, "error")
                } else InfoCardStore.publish(kind, owner, data.toString())
            } catch (e: Exception) {
                val auth = (e is QzClient.QzException && e.kind == QzClient.QzException.Kind.AUTH) ||
                    (e is YxyClient.YxyException && e.kind == YxyClient.YxyException.Kind.AUTH)
                InfoCardStore.status(kind, owner, if (auth) "auth" else "error")
            }
        }
        InfoCardWidget.updateAll(applicationContext)
        // A failed service waits for the next interval; no unbounded retry or login loop.
        return Result.success()
    }
    companion object {
        fun ids(ctx: Context): IntArray = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, InfoCardWidget::class.java))
        fun schedule(ctx: Context) {
            val work = WorkManager.getInstance(ctx)
            if (BalanceAlerts.enabledKinds().isEmpty() && ids(ctx).none { id -> InfoCardStore.options(ctx, id).let { it.services().isNotEmpty() } }) {
                work.cancelUniqueWork("info_card_refresh"); return
            }
            work.enqueueUniquePeriodicWork("info_card_refresh", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<InfoCardRefreshWorker>(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        }
    }
}
