package com.hzu.campus.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.*
import com.hzu.campus.data.InfoCardStore

/** Each widget instance owns its selection; Cancel leaves its previous selection intact. */
class InfoCardConfigActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(this)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID ||
            manager.getAppWidgetInfo(id)?.provider != ComponentName(this, InfoCardWidget::class.java)) { finish(); return }
        val density = resources.displayMetrics.density
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24*density).toInt(), (24*density).toInt(), (24*density).toInt(), 0) }
        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
        layout.addView(TextView(this).apply { text = "桌面信息卡"; textSize = 24f })
        layout.addView(TextView(this).apply { text = "为这张卡片选择内容。余额展示应用最近一次查询结果，水电跟随当前选择的寝室。"; textSize = 15f })
        val group = RadioGroup(this)
        val titles = listOf("下节课", "易校园水电", "趣智钱包")
        titles.forEachIndexed { index, title -> group.addView(RadioButton(this).apply { this.id = index + 1; text = title; minHeight = (56*density).toInt() }) }
        val selection = savedInstanceState?.getInt("selection") ?: (InfoCardStore.kinds.indexOf(InfoCardStore.kind(this, id)).coerceAtLeast(0) + 1)
        group.check(selection)
        layout.addView(group)
        layout.addView(Button(this).apply {
            text = "保存到桌面"
            setOnClickListener {
                InfoCardStore.save(this@InfoCardConfigActivity, id, InfoCardStore.kinds[group.checkedRadioButtonId - 1])
                InfoCardWidget.update(this@InfoCardConfigActivity, id)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        layout.addView(Button(this).apply { text = "取消"; setOnClickListener { finish() } })
        selectionGroup = group
    }
    private var selectionGroup: RadioGroup? = null
    override fun onSaveInstanceState(outState: Bundle) {
        selectionGroup?.let { outState.putInt("selection", it.checkedRadioButtonId) }
        super.onSaveInstanceState(outState)
    }
}
