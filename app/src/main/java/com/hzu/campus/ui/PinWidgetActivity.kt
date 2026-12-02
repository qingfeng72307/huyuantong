package com.hzu.campus.ui

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.widget.Toast

class PinWidgetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = AppWidgetManager.getInstance(this)
        if (Build.VERSION.SDK_INT < 26 || !manager.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "请长按桌面空白处 → 小部件 → 湖院通信息卡", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val providers = listOf(InfoCardWidget::class.java, TodayWidget::class.java, NextClassWidget::class.java)
        AlertDialog.Builder(this).setTitle("添加桌面卡片")
            .setItems(arrayOf("信息卡（可选择下节课、水电、钱包）", "今日课表", "下节课")) { _, index ->
                val accepted = manager.requestPinAppWidget(ComponentName(this, providers[index]), null, null)
                Toast.makeText(this, if (accepted) "请确认添加，添加后可点击卡片上的设置选择内容"
                    else "请长按桌面空白处手动添加小部件", Toast.LENGTH_LONG).show()
                finish()
            }.setOnCancelListener { finish() }.show()
    }
}
