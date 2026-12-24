package com.hzu.campus.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hzu.campus.data.*

object ReminderScheduler {
    const val ACTION = "com.hzu.campus.REMIND_CLASS"
    private fun alarm(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private fun pending(ctx: Context) = PendingIntent.getBroadcast(ctx, 7211,
        Intent(ctx, ReminderReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun exactAllowed(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 || alarm(ctx).canScheduleExactAlarms()

    fun refresh(ctx: Context) = synchronized(CourseState.lock) {
        try {
            val manager = alarm(ctx)
            val pi = pending(ctx)
            manager.cancel(pi)
            CredStore.raw.edit().remove("reminder_next_at").putString("reminder_mode", "inactive").apply()
            ClassReminder.ensureChannel(ctx)
            // 手动切到非当前学期（看下学期/上学期）时不排提醒，避免按错学期误报
            val viewingOtherTerm = !CredStore.selectedXnm.isNullOrBlank() &&
                (CredStore.selectedXnm + "-" + (CredStore.selectedXqm ?: "") !=
                 com.hzu.campus.data.SyncPolicy.term(System.currentTimeMillis()).let { it.year + "-" + it.code })
            if (viewingOtherTerm) return@synchronized
            if (!CredStore.reminderEnabled || !CredStore.termConfirmed || !ClassReminder.hasPermission(ctx)) return@synchronized
            ClassReminder.checkAndNotify(ctx)
            val now = System.currentTimeMillis()
            var next = ReminderPlan.next(TimetableCache.load().first, CredStore.termStart, CredStore.termWeeks,
                CredStore.reminderLeadMin, now) { CredStore.raw.getBoolean(it, false) } ?: return@synchronized
            // A failed delivery gets a bounded retry, never an immediate broadcast loop.
            var trigger = if (next.notifyAt <= now) now + 60_000 else next.notifyAt
            if (trigger >= next.startsAt) {
                // No retry window remains, but later courses must still be scheduled.
                next = ReminderPlan.next(TimetableCache.load().first, CredStore.termStart, CredStore.termWeeks,
                    CredStore.reminderLeadMin, now + 60_000) { CredStore.raw.getBoolean(it, false) } ?: return@synchronized
                trigger = maxOf(next.notifyAt, now + 60_000)
            }
            var exact = exactAllowed(ctx)
            try {
                if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } catch (_: SecurityException) {
                // Permission may be revoked between the check and scheduling.
                exact = false
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
            CredStore.raw.edit().putLong("reminder_next_at", trigger)
                .putString("reminder_mode", if (exact) "exact" else "inexact").apply()
        } catch (_: Exception) {
            CredStore.raw.edit().remove("reminder_next_at").putString("reminder_mode", "error").apply()
        }
    }

    fun dataChanged(ctx: Context) {
        refresh(ctx)
        TodayWidget.updateAll(ctx)
        NextClassWidget.updateAll(ctx)
        InfoCardWidget.updateAll(ctx)
    }
}

/** Uses current local data instead of trusting stale course details in an Intent. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        kotlin.concurrent.thread(name = "course-reminder") {
            try { ReminderScheduler.dataChanged(context.applicationContext) }
            finally { pending.finish() }
        }
    }
}
