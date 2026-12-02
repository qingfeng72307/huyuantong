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
import com.hzu.campus.data.TimetableCache
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 4x2 课表小组件（小米课程表风格，2026-11-28 按用户模板重构）：
 *   头部：📅 今天/星期四    第N周
 *   每节课一张圆角白卡片：起始/结束时间（上下） | 彩色竖条 | 课程名
 *     + 第N-M节|教室|老师；正在上的课竖条变绿并显示"还有X分钟下课"
 *   底部：其他N节课程 •••（点击进 App）
 *   当天全部上完 → 自动切明日课程预告
 *
 * 数据源：TimetableCache（教务+手动课合并推送后的完整 slots）
 */
class TodayWidget : AppWidgetProvider() {

    companion object {
        private val CARD_ID = intArrayOf(
            R.id.w_card0, R.id.w_card1, R.id.w_card2, R.id.w_card3
        )
        private val C_START = intArrayOf(
            R.id.w_c0_start, R.id.w_c1_start, R.id.w_c2_start, R.id.w_c3_start
        )
        private val C_END = intArrayOf(
            R.id.w_c0_end, R.id.w_c1_end, R.id.w_c2_end, R.id.w_c3_end
        )
        private val C_NAME = intArrayOf(
            R.id.w_c0_name, R.id.w_c1_name, R.id.w_c2_name, R.id.w_c3_name
        )
        private val C_INFO = intArrayOf(
            R.id.w_c0_info, R.id.w_c1_info, R.id.w_c2_info, R.id.w_c3_info
        )
        private val C_LEFT = intArrayOf(
            R.id.w_c0_left, R.id.w_c1_left, R.id.w_c2_left, R.id.w_c3_left
        )

        fun updateAll(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, TodayWidget::class.java))
                ids.forEach { id ->
                    try { mgr.updateAppWidget(id, buildViews(ctx)) } catch (_: Throwable) { }
                }
                try { NextClassWidget.updateAll(ctx) } catch (_: Throwable) { }
            } catch (_: Throwable) { }
        }

        private fun slotsOfDay(dayOffset: Int, week: Int): List<TimetableCache.Slot> {
            val cal = com.hzu.campus.data.TermCalendar.calendar()
            cal.add(Calendar.DAY_OF_MONTH, dayOffset)
            val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> 7
                else -> cal.get(Calendar.DAY_OF_WEEK) - 1
            }
            return try {
                TimetableCache.slotsForDay(dow, week)
            } catch (_: Throwable) { emptyList() }
        }

        private fun buildViews(ctx: Context): RemoteViews {
            try {
                return buildViewsInner(ctx)
            } catch (_: Throwable) {
                val v = RemoteViews(ctx.packageName, R.layout.widget_today)
                try {
                    v.setTextViewText(R.id.w_date, "湖院通")
                    v.setTextViewText(R.id.w_week, "")
                    v.setTextViewText(R.id.w_more, "")
                    for (id in CARD_ID) v.setViewVisibility(id, android.view.View.GONE)
                    v.setViewVisibility(R.id.w_empty, android.view.View.VISIBLE)
                    v.setTextViewText(R.id.w_empty, "打开湖院通查看课表")
                } catch (_: Throwable) { }
                return v
            }
        }

        private fun buildViewsInner(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_today)

            val cal = com.hzu.campus.data.TermCalendar.calendar()
            val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val lastEndMin = 20 * 60 + 10
            val todayDone = nowMin >= lastEndMin
            val dayOffset = if (todayDone) 1 else 0

            val dowNames = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
            val showCal = com.hzu.campus.data.TermCalendar.calendar()
            showCal.add(Calendar.DAY_OF_MONTH, dayOffset)
            val dowShow = when (showCal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> 7
                else -> showCal.get(Calendar.DAY_OF_WEEK) - 1
            }
            val prefix = if (dayOffset == 1) "明日课程预告/" else "今天/"
            v.setTextViewText(R.id.w_date, "$prefix${dowNames[dowShow - 1]}")
            val weekShow = if (CredStore.termConfirmed) com.hzu.campus.data.TermCalendar.week(CredStore.termStart, showCal.timeInMillis) else 0
            v.setTextViewText(R.id.w_week, if (CredStore.termConfirmed) "第$weekShow 周" else "待确认学期")

            val pi = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.w_root, pi)

            val slots = slotsOfDay(dayOffset, weekShow)

            for (id in CARD_ID) v.setViewVisibility(id, android.view.View.GONE)
            v.setViewVisibility(R.id.w_empty, android.view.View.GONE)
            v.setViewVisibility(R.id.w_more, android.view.View.GONE)

            if (!CredStore.isBound()) {
                v.setViewVisibility(R.id.w_empty, android.view.View.VISIBLE)
                v.setTextViewText(R.id.w_empty, "打开湖院通绑定教务")
                return v
            }
            if (!CredStore.termConfirmed) {
                v.setViewVisibility(R.id.w_empty, android.view.View.VISIBLE)
                v.setTextViewText(R.id.w_empty, "请先确认学期设置")
                return v
            }
            if (slots.isEmpty()) {
                v.setViewVisibility(R.id.w_empty, android.view.View.VISIBLE)
                v.setTextViewText(R.id.w_empty, "这天没有课")
                return v
            }

            // 逐卡片填充（最多 4 张；状态：上课中=绿条+剩余分钟，未开始=空，已结束不显示）
            var shown = 0
            for (s in slots) {
                if (shown >= 4) break
                val startIdx = s.start - 1
                if (startIdx !in 0..11) continue
                val startMin = (8 * 60 + 15) + periodOffsets[startIdx]
                // 每节课 45 分钟 + 5 分钟休息（用固定时长近似），结束时间取下一节开始
                val endIdx = s.end - 1
                val endMin = if (endIdx in 0..11) (8 * 60 + 15) + periodOffsets[endIdx] + 45
                             else startMin + 90

                val isCurrent = nowMin in startMin..endMin
                val isPast = nowMin > endMin
                if (isPast && dayOffset == 0) continue   // 已结束的课不再显示（用户要求）

                val i = shown
                v.setViewVisibility(CARD_ID[i], android.view.View.VISIBLE)
                v.setTextViewText(C_START[i], fmtMin(startMin))
                v.setTextViewText(C_END[i], fmtMin(endMin))
                v.setTextViewText(C_NAME[i], s.courseName)

                val info = "第" + s.start + "-" + s.end + "节 | " +
                        s.classroom.ifBlank { "教室待定" } +
                        (if (s.teacher.isNotBlank()) " | " + s.teacher else "") +
                        (if (s.note.isNotBlank()) " | " + s.note else "")
                v.setTextViewText(C_INFO[i], info)

                // 竖条颜色：正在上=绿色，未开始=蓝色
                val barColor = if (isCurrent) "#1B9E4B" else "#2F6BEE"
                // RemoteViews 不支持 setInt 对 View 背景（颜色可 setColorFilter 但不稳），
                // 预备两套竖条 drawable 不可行 → 用 setTextViewText 的背景不可行。
                // 简化：统一蓝色竖条，上课中在 w_cX_left 显示"剩余X分钟"（绿字）标识。
                v.setTextViewText(C_LEFT[i],
                    if (isCurrent) "剩" + (endMin - nowMin) + "分钟" else "")

                shown++
            }

            if (shown < slots.size) {
                v.setViewVisibility(R.id.w_more, android.view.View.VISIBLE)
                v.setTextViewText(R.id.w_more, "其他" + (slots.size - shown) + "节课程 •••")
            }
            return v
        }

        // 节次开始时间偏移（分钟，自 08:15 起），与 PERIOD_START_MIN 同步
        private val periodOffsets = intArrayOf(
            0, 45, 105, 150, 195,          // 1-5 节
            315, 360, 420, 465,          // 6-9 节
            585, 630, 675                // 10-12 节
        )

        private fun fmtMin(minOfDay: Int): String {
            val h = minOfDay / 60
            val m = minOfDay % 60
            return String.format(Locale.CHINA, "%02d:%02d", h, m)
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
