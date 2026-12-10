package com.hzu.campus.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.hzu.campus.R
import com.hzu.campus.data.CredStore
import com.hzu.campus.data.NextClass
import java.util.Calendar

/**
 * 2x2 小号小组件：只显示「下一节课」名称 + 时间。
 * 与 TodayWidget 共用同一份 timetableCache 数据。
 */
class NextClassWidget : AppWidgetProvider() {

    companion object {
        fun updateAll(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, NextClassWidget::class.java))
                ids.forEach { id ->
                    try { mgr.updateAppWidget(id, buildViews(ctx)) } catch (_: Throwable) { }
                }
            } catch (_: Throwable) { }
        }

        private fun buildViews(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_next)
            try {
                val next = try {
                    if (CredStore.termConfirmed) NextClass.find(com.hzu.campus.data.TimetableCache.combined(), CredStore.termStart) else null
                } catch (_: Throwable) { null }

                if (next == null) {
                    v.setTextViewText(R.id.w2_head, if (CredStore.termConfirmed) "今天没有课了" else "请先确认学期设置")
                    v.setTextViewText(R.id.w2_name, "—")
                    v.setTextViewText(R.id.w2_time, "")
                } else {
                    v.setTextViewText(R.id.w2_head,
                        if (next.minutesUntil <= 0) "正在上课"
                        else "下节课 · " + next.minutesUntil + " 分钟后")
                    v.setTextViewText(R.id.w2_name, next.courseName)
                    val hhmm = String.format(
                        java.util.Locale.CHINA, "%02d:%02d",
                        next.startMinOfDay / 60, next.startMinOfDay % 60
                    )
                    v.setTextViewText(R.id.w2_time,
                        "第 " + next.period + " 节 " + hhmm + " · " + next.classroom.ifBlank { "教室待定" })
                }

                val pi = PendingIntent.getActivity(
                    ctx, 401, Intent(ctx, MainActivity::class.java).putExtra("page", "schedule"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                v.setOnClickPendingIntent(R.id.w2_root, pi)
            } catch (_: Throwable) {
                // 任何异常都不让系统报载入出现问题：回退到默认文案
                try {
                    v.setTextViewText(R.id.w2_head, "湖院通")
                    v.setTextViewText(R.id.w2_name, "打开查看课表")
                    v.setTextViewText(R.id.w2_time, "")
                } catch (_: Throwable) { }
            }
            return v
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            try { mgr.updateAppWidget(id, buildViews(ctx)) } catch (_: Throwable) { }
        }
    }

    override fun onEnabled(ctx: Context) { updateAll(ctx) }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        try { updateAll(ctx) } catch (_: Throwable) { }
    }
}
