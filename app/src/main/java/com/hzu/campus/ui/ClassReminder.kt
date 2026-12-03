package com.hzu.campus.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hzu.campus.R
import com.hzu.campus.data.CredStore
import com.hzu.campus.data.NextClass
import com.hzu.campus.data.TimetableCache
import com.hzu.campus.data.ReminderPolicy
import com.hzu.campus.data.DeliveryGate
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local course reminders. Successful deliveries are deduplicated per course and date. */
object ClassReminder {

    const val CHANNEL_ID = "class_reminder"

    private val deliveryGate = DeliveryGate()

    fun ensureChannel(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID, "上课提醒", NotificationManager.IMPORTANCE_HIGH
        )
        ch.description = "按设置的提前时间提醒上课"
        nm.createNotificationChannel(ch)
    }

    fun hasPermission(ctx: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    fun cancelCourseNotifications(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.activeNotifications.filter { it.tag?.startsWith("reminder_sent_") == true }
            .forEach { nm.cancel(it.tag, it.id) }
    }

    /** Explicit diagnostic; never changes real-course delivery markers. */
    fun testNotification(ctx: Context): Boolean {
        ensureChannel(ctx)
        if (!hasPermission(ctx)) return false
        return runCatching {
            val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("湖院通 · 测试提醒")
                .setContentText("通知发送成功；实际课程提醒还需要确认学期和调度权限。")
                .setAutoCancel(true).build()
            post(ctx, "reminder_test", 0, notification)
            true
        }.getOrDefault(false)
    }

    fun checkAndNotify(ctx: Context): Boolean = synchronized(com.hzu.campus.data.CourseState.lock) {
        ensureChannel(ctx)
        if (!CredStore.reminderEnabled || !hasPermission(ctx) || !CredStore.termConfirmed) return false
        val now = com.hzu.campus.data.TermCalendar.calendar()
        val day = com.hzu.campus.data.TermCalendar.day(now.timeInMillis)
        val week = NextClass.currentWeekOf(CredStore.termStart)
        if (week !in 1..CredStore.termWeeks) return false
        val weekday = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val lead = CredStore.reminderLeadMin
        val slots = TimetableCache.load().first
        var sent = false
        for (slot in ReminderPolicy.due(slots, weekday, week, minute, lead)) {
            val key = com.hzu.campus.data.ReminderPlan.key(slot, day)
            // Honor markers written by the previous version during same-day upgrades.
            if (CredStore.raw.getBoolean("notified_${day}_${slot.start}_${slot.courseName}", false)) {
                CredStore.raw.edit().putBoolean(key, true).apply()
                continue
            }
            val start = NextClass.PERIOD_START_MIN[slot.start - 1]
            val next = NextClass.Next(slot.courseName, slot.classroom, start, start - minute, slot.start)
            val delivered = deliveryGate.deliver(
                alreadySent = { CredStore.raw.getBoolean(key, false) },
                send = { sendCourse(ctx, next, lead, key) },
                markSent = {
                    val edit = CredStore.raw.edit()
                    CredStore.raw.all.keys.filter {
                        (it.startsWith("notified_") && !it.startsWith("notified_${day}_")) ||
                            (it.startsWith("reminder_sent_") && !it.startsWith("reminder_sent_${day}_"))
                    }.forEach { edit.remove(it) }
                    edit.putBoolean(key, true).apply()
                }
            )
            sent = delivered || sent
        }
        return sent
    }

    private fun sendCourse(ctx: Context, next: NextClass.Next, lead: Int, key: String) {
        val hhmm = String.format(
            Locale.CHINA, "%02d:%02d",
            next.startMinOfDay / 60, next.startMinOfDay % 60
        )
        val when2 = if (next.minutesUntil == 0) "正在上课" else (next.minutesUntil.toString() + " 分钟后上课（提醒设置 " + lead + " 分钟）")
        val big = "第 " + next.period + " 节 " + hhmm + "\n" +
                (next.classroom.ifBlank { "教室待定" })

        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(when2 + "：" + next.courseName)
            .setContentText(big.replace("\n", " · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        post(ctx, key, 1, n)
    }

    private fun post(ctx: Context, tag: String, id: Int, notification: android.app.Notification) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Notification permission is not granted")
        }
        NotificationManagerCompat.from(ctx).notify(tag, id, notification)
    }
}
