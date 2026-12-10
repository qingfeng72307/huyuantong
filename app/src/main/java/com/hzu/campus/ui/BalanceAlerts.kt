package com.hzu.campus.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hzu.campus.CampusApp
import com.hzu.campus.R
import com.hzu.campus.data.CredStore
import com.hzu.campus.data.InfoCardData
import com.hzu.campus.data.InfoCardStore
import com.hzu.campus.data.TermCalendar
import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BalanceAlerts {
    const val CHANNEL = "balance_alerts"
    val kinds = listOf("wallet", "utilities")
    private fun enabled(kind: String, owner: String?) =
        owner != null && owner == CredStore.raw.getString("balance_alert_owner_$kind", null)

    fun enabledKinds() = kinds.filter { enabled(it, InfoCardStore.owner(it)) }

    @Synchronized
    fun accountChanged(ctx: Context, kind: String) {
        val previous = CredStore.raw.getString("balance_alert_owner_$kind", null) ?: return
        if (previous != InfoCardStore.owner(kind)) setEnabled(ctx, kind, false)
    }

    private fun manager(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java)

    @Synchronized
    fun setEnabled(ctx: Context, kind: String, value: Boolean) {
        require(kind in kinds)
        val owner = InfoCardStore.owner(kind)
        if (value) requireNotNull(owner) { "请先绑定该服务" }
        if (value && enabled(kind, owner)) return
        if (value && Build.VERSION.SDK_INT >= 26) manager(ctx).createNotificationChannel(
            NotificationChannel(CHANNEL, "低余额提醒", NotificationManager.IMPORTANCE_DEFAULT))
        CredStore.raw.edit().putString("balance_alert_owner_$kind", owner.takeIf { value })
            .remove("balance_alert_sent_$kind").apply()
        if (!value) manager(ctx).cancel(kind, 701)
        InfoCardRefreshWorker.schedule(ctx)
    }

    fun canNotify(ctx: Context): Boolean = NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 26 || manager(ctx).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE)

    @Synchronized
    fun onReading(kind: String, owner: String, data: String) {
        if (!enabled(kind, owner) || owner != InfoCardStore.owner(kind)) return
        val low = InfoCardData.lowBalance(kind, Json.parseToJsonElement(data).jsonObject) ?: return
        val key = "balance_alert_sent_$kind"
        val ctx = CampusApp.instance
        if (!low) {
            CredStore.raw.edit().remove(key).apply()
            manager(ctx).cancel(kind, 701)
            return
        }
        if (CredStore.raw.getBoolean(key, false) || !canNotify(ctx)) return
        val time = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).apply { timeZone = TermCalendar.zone }.format(Date())
        val label = if (kind == "wallet") "洗澡热水" else "宿舍水电"
        val open = PendingIntent.getActivity(ctx, 720 + kinds.indexOf(kind),
            Intent(ctx, MainActivity::class.java).putExtra("page", "services"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("$label · 余额低于 10 元").setContentText("$time 查询 · 点击查看服务")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open).build()
        try {
            manager(ctx).notify(kind, 701, notification)
            CredStore.raw.edit().putBoolean(key, true).apply()
        } catch (_: SecurityException) { /* Permission can be revoked after the check. */ }
    }
}
