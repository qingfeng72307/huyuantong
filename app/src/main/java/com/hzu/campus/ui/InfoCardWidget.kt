package com.hzu.campus.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.hzu.campus.R
import com.hzu.campus.data.*
import java.text.SimpleDateFormat
import java.util.Locale

class InfoCardWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { ids.forEach { update(context, it) } }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) { update(context, id) }
    override fun onDeleted(context: Context, ids: IntArray) { InfoCardStore.delete(context, ids) }
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        InfoCardStore.restore(context, oldWidgetIds, newWidgetIds)
        newWidgetIds.forEach { update(context, it) }
    }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) updateAll(context)
    }
    companion object {
        // Keep a strong reference: SharedPreferences holds listeners weakly.
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.endsWith("_widget_snapshot") || key in setOf("tt_cache", "custom_courses_v2", "term_start",
                    "term_confirmed", "term_weeks", "qz_session", "qz_phone", "yxy_ymid", "yxy_cookie", "yxy_room")) {
                updateAll(com.hzu.campus.CampusApp.instance)
            }
        }
        fun observe() { CredStore.raw.registerOnSharedPreferenceChangeListener(listener) }
        fun updateAll(ctx: Context) {
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, InfoCardWidget::class.java)).forEach { update(ctx, it) }
        }
        fun update(ctx: Context, id: Int) {
            val manager = AppWidgetManager.getInstance(ctx)
            val kind = InfoCardStore.kind(ctx, id)
            var at = 0L
            val card = if (kind == "course") {
                val next = NextClass.find(TimetableCache.combined(), CredStore.termStart)
                when {
                    !CredStore.termConfirmed -> InfoCardData.Card("下节课", "待确认学期", "请在学期设置中确认开学日期")
                    next == null -> InfoCardData.Card("下节课", "今天没有课了", "打开应用查看课表")
                    else -> InfoCardData.Card(if (next.minutesUntil <= 0) "正在上课" else "下节课", next.courseName,
                        "%02d:%02d · 第%d节\n%s".format(next.startMinOfDay / 60, next.startMinOfDay % 60, next.period, next.classroom.ifBlank { "教室待定" }))
                }
            } else if (kind != null) {
                val snapshot = InfoCardStore.snapshot(kind)
                val parsed = InfoCardData.balance(kind, snapshot?.first)
                at = snapshot?.second ?: 0L
                parsed ?: InfoCardData.Card(if (kind == "wallet") "趣智钱包" else "宿舍水电",
                    if (InfoCardStore.owner(kind) == null) "请先绑定" else "待查询", "请打开服务页刷新一次")
            } else InfoCardData.Card("湖院通信息卡", "选择内容", "点击设置配置这张卡片")
            val views = RemoteViews(ctx.packageName, R.layout.widget_info_card)
            views.setTextViewText(R.id.info_title, card.title)
            views.setTextViewText(R.id.info_value, card.value)
            views.setTextViewText(R.id.info_detail, card.detail)
            val options = manager.getAppWidgetOptions(id)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            val compact = height < 180
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110) >= 220
            views.setTextViewTextSize(R.id.info_value, android.util.TypedValue.COMPLEX_UNIT_SP, if (wide && !compact) 24f else 18f)
            views.setInt(R.id.info_value, "setMaxLines", if (compact) 1 else 2)
            views.setViewVisibility(R.id.info_detail, if (compact) View.GONE else View.VISIBLE)
            views.setInt(R.id.info_detail, "setMaxLines", if (wide && height >= 240) 4 else 2)
            views.setTextViewText(R.id.info_updated, if (kind == "course" && compact) card.detail.substringBefore("\n") else if (at == 0L) "" else "更新 " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).apply { timeZone = TermCalendar.zone }.format(java.util.Date(at)))
            views.setViewVisibility(R.id.info_updated, if (at > 0L || (kind == "course" && compact)) View.VISIBLE else View.GONE)
            val config = Intent(ctx, InfoCardConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(android.net.Uri.parse("hzu-widget://configure/$id"))
            val configure = PendingIntent.getActivity(ctx, id, config, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.info_configure, configure)
            val open = Intent(ctx, MainActivity::class.java).putExtra("page", if (kind == "course") "schedule" else "services")
                .setData(android.net.Uri.parse("hzu-widget://open/$id"))
            views.setOnClickPendingIntent(R.id.info_content, if (kind == null) configure else PendingIntent.getActivity(ctx, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, views)
        }
    }
}
