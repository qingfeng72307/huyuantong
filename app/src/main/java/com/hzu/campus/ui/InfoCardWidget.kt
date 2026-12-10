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
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { ids.forEach { update(context, it) }; InfoCardRefreshWorker.schedule(context) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) { update(context, id) }
    override fun onDeleted(context: Context, ids: IntArray) { InfoCardStore.delete(context, ids); InfoCardRefreshWorker.schedule(context) }
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        InfoCardStore.restore(context, oldWidgetIds, newWidgetIds)
        newWidgetIds.forEach { update(context, it) }; InfoCardRefreshWorker.schedule(context)
    }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) updateAll(context)
    }
    companion object {
        // Keep a strong reference: SharedPreferences holds listeners weakly.
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "qz_session", "qz_phone" -> BalanceAlerts.accountChanged(com.hzu.campus.CampusApp.instance, "wallet")
                "yxy_ymid", "yxy_cookie", "yxy_room" -> BalanceAlerts.accountChanged(com.hzu.campus.CampusApp.instance, "utilities")
            }
            if (key == null || key.endsWith("_widget_snapshot") || key.endsWith("_widget_status") || key in setOf("tt_cache", "custom_courses_v2", "term_start",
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
            val settings = InfoCardStore.options(ctx, id)
            if (InfoCardStore.kind(ctx, id) == null || settings.contents.size == 1) {
                manager.updateAppWidget(id, render(ctx, id, InfoCardStore.kind(ctx, id), settings))
            } else {
                val wide = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110) >= 300
                val horizontal = settings.horizontal && wide
                val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                if (!horizontal && height < settings.contents.size * 110) {
                    val small = render(ctx, id, settings.contents.first(), settings)
                    small.setTextViewText(R.id.info_title, "组合卡 · 放大以显示全部")
                    manager.updateAppWidget(id, small)
                    return
                }
                val group = RemoteViews(ctx.packageName, R.layout.widget_info_group)
                group.setInt(R.id.info_panels, "setOrientation", if (horizontal) 0 else 1)
                group.removeAllViews(R.id.info_panels)
                settings.contents.forEach { kind -> group.addView(R.id.info_panels, render(ctx, id, kind, settings, true, horizontal)) }
                manager.updateAppWidget(id, group)
            }
        }
        private fun render(ctx: Context, id: Int, kind: String?, settings: InfoCardOptions, grouped: Boolean = false, horizontal: Boolean = false): RemoteViews {
            val manager = AppWidgetManager.getInstance(ctx)
            val options = manager.getAppWidgetOptions(id)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            val cellHeight = if (grouped && !horizontal) height / settings.contents.size else height
            val compact = cellHeight < 180
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110) >= 220
            var at = 0L
            var card = if (kind == "course") {
                val next = NextClass.find(TimetableCache.combined(), CredStore.termStart)
                when {
                    !CredStore.termConfirmed -> InfoCardData.Card("下节课", "待确认学期", "请在学期设置中确认开学日期")
                    next == null -> InfoCardData.Card("下节课", "今天没有课了", "打开应用查看课表")
                    else -> {
                        val time = "%02d:%02d".format(Locale.CHINA, next.startMinOfDay / 60, next.startMinOfDay % 60)
                        val room = next.classroom.ifBlank { "教室待定" }
                        InfoCardData.Card(if (next.minutesUntil <= 0) "正在上课" else "下节课", next.courseName,
                            if (compact) "$time · $room" else "$time · 第${next.period}节\n$room")
                    }
                }
            } else if (kind != null) {
                val snapshot = InfoCardStore.snapshot(kind)
                val parsed = InfoCardData.balance(kind, snapshot?.first)
                at = snapshot?.second ?: 0L
                parsed ?: InfoCardData.Card(if (kind == "wallet") "趣智钱包" else "宿舍水电",
                    if (InfoCardStore.owner(kind) == null) "请先绑定" else "待查询", "请打开服务页刷新一次")
            } else InfoCardData.Card("湖院通信息卡", "选择内容", "点击设置配置这张卡片")
            card = InfoCardData.visible(card, settings.hidden)
            val views = RemoteViews(ctx.packageName, if (!grouped) R.layout.widget_info_card else if (horizontal) R.layout.widget_info_panel_horizontal else R.layout.widget_info_panel)
            views.setTextViewText(R.id.info_title, card.title)
            views.setTextViewText(R.id.info_value, card.value)
            views.setTextViewText(R.id.info_detail, card.detail)
            views.setTextViewTextSize(R.id.info_value, android.util.TypedValue.COMPLEX_UNIT_SP, if (wide && !compact) 24f else 18f)
            views.setInt(R.id.info_value, "setMaxLines", if (compact) 1 else 2)
            views.setViewVisibility(R.id.info_detail, if (compact) View.GONE else View.VISIBLE)
            views.setInt(R.id.info_detail, "setMaxLines", if (wide && height >= 240) 4 else 2)
            val status = if (kind == "course" || kind == null) null else InfoCardStore.status(kind)
            val warning = when {
                settings.hidden -> "隐私模式"
                status == "auth" -> "登录失效，请打开应用"
                status == "room" -> "请先选择寝室"
                status == "error" -> "刷新失败，保留上次数据"
                at > 0 && InfoCardOptions.stale(at, System.currentTimeMillis()) -> "数据较旧 · "
                else -> ""
            }
            views.setTextViewText(R.id.info_updated, if (warning.isNotBlank() && !warning.endsWith(" · ")) warning else if (kind == "course" && compact) card.detail else if (at == 0L) "" else warning + "更新 " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).apply { timeZone = TermCalendar.zone }.format(java.util.Date(at)))
            views.setInt(R.id.info_updated, "setMaxLines", if (compact && kind == "course") 2 else 1)
            views.setViewVisibility(R.id.info_updated, if (warning.isNotBlank() || at > 0L || (kind == "course" && compact)) View.VISIBLE else View.GONE)
            val config = Intent(ctx, InfoCardConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(android.net.Uri.parse("hzu-widget://configure/$id"))
            val configure = PendingIntent.getActivity(ctx, id, config, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.info_configure, configure)
            val open = Intent(ctx, MainActivity::class.java).putExtra("page", if (kind == "course") "schedule" else "services").putExtra("card", kind)
                .setData(android.net.Uri.parse("hzu-widget://open/$id/$kind"))
            views.setOnClickPendingIntent(R.id.info_content, if (kind == null) configure else PendingIntent.getActivity(ctx, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            val dark = settings.theme == "dark"
            views.setInt(R.id.info_root, "setBackgroundResource", when (settings.theme) {
                "dark" -> R.drawable.widget_bg_dark; "blue" -> R.drawable.widget_bg_blue; else -> R.drawable.widget_bg
            })
            for (view in listOf(R.id.info_title, R.id.info_detail, R.id.info_updated, R.id.info_configure))
                views.setTextColor(view, android.graphics.Color.parseColor(if (dark) "#CDD6E5" else "#354965"))
            views.setTextColor(R.id.info_value, android.graphics.Color.parseColor(if (dark) "#FFFFFF" else "#0E1522"))
            return views
        }
    }
}
