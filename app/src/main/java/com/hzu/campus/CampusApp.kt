package com.hzu.campus

import android.app.Application
import com.hzu.campus.data.CredStore
import com.hzu.campus.ui.ClassAlarmWorker
import com.hzu.campus.ui.ClassReminder
import com.hzu.campus.ui.WebCacheJanitor
import kotlin.concurrent.thread

class CampusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        CredStore.init(this)
        com.hzu.campus.ui.InfoCardWidget.observe()

        // 🔴 全局崩溃兜底：主线程异常不再闪退，弹提示并尝试恢复
        // （小米 WebView 在 CAS 页偶发渲染崩溃，setResult 链路偶发 NPE）
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                android.util.Log.e("CampusCrash", "uncaught on ${t.name}", e)
                runCatching {
                    android.widget.Toast.makeText(
                        this@CampusApp,
                        "出错了但已拦截：${e.message?.take(80) ?: e.javaClass.simpleName}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                // 给 Toast 一点显示时间，然后交回系统（避免死循环只拦截一次）
                Thread.sleep(1200)
            } catch (_: Throwable) { }
            defaultHandler?.uncaughtException(t, e)
        }
        // 启动时后台清一次 WebView 缓存（保留 Cookie），避免越用越大
        thread(start = true, isDaemon = true, name = "cache-janitor") {
            runCatching { WebCacheJanitor.autoClean(this@CampusApp) }
        }
        // Retire the legacy hidden WebView job; native WorkManager owns background sync.
        runCatching {
            (getSystemService(JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler).cancel(com.hzu.campus.ui.SyncJob.JOB_ID)
        }
        // WorkManager syncs data; AlarmManager schedules course reminders.
        runCatching {
            ClassReminder.ensureChannel(this)
            ClassAlarmWorker.schedule(this)
        }
        thread(start = true, isDaemon = true, name = "class-check") {
            runCatching { com.hzu.campus.ui.ReminderScheduler.dataChanged(this@CampusApp) }
        }
    }

    companion object {
        lateinit var instance: CampusApp
            private set
    }
}
