package com.hzu.campus.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.hzu.campus.R

/** Compatibility helper for pinning the existing timetable widget. */
object WidgetInstaller {

    fun requestPin(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 26) return "unsupported"
        val mgr = ctx.getSystemService(Context.APPWIDGET_SERVICE) as? AppWidgetManager
            ?: return "unsupported"
        if (!mgr.isRequestPinAppWidgetSupported) return "unsupported"

        return try {
            val provider = ComponentName(ctx, TodayWidget::class.java)
            mgr.requestPinAppWidget(provider, Bundle.EMPTY, null)
            "requested"
        } catch (e: Exception) {
            "error"
        }
    }

    fun toastResult(ctx: Context, result: String) {
        when (result) {
            "requested" -> Toast.makeText(ctx,
                "请在系统弹窗里点「添加」确认", Toast.LENGTH_LONG).show()
            "miui" -> Toast.makeText(ctx,
                "小米桌面不支持一键创建。方法：长按桌面空白处 → 添加小部件 → 找到「湖院通」→ 拖到桌面",
                Toast.LENGTH_LONG).show()
            "unsupported" -> Toast.makeText(ctx,
                "这个桌面不支持一键创建。方法：长按桌面 → 小部件 → 湖院通",
                Toast.LENGTH_LONG).show()
            else -> Toast.makeText(ctx,
                "创建失败，请长按桌面手动添加小部件", Toast.LENGTH_LONG).show()
        }
    }
}
