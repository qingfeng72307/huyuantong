package com.hzu.campus.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.*

/** Small native companion to the WebView design; all sizing remains density/font-scale aware. */
class CampusControls(private val activity: Activity) {
    private val dark = AppAppearance.dark(activity)
    private val surface = Color.parseColor(if (dark) "#1C1C1E" else "#FFFFFF")
    private val text = Color.parseColor(if (dark) "#F5F5F7" else "#191A20")
    private val muted = Color.parseColor(if (dark) "#B1B1BB" else "#626573")
    private val accent = Color.rgb(0, 122, 255)
    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    fun root(title: String, subtitle: String): LinearLayout {
        AppAppearance.apply(activity)
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        val scroll = ScrollView(activity).apply {
            isFillViewport = true; setBackgroundColor(Color.parseColor(if (dark) "#000000" else "#F2F2F7")); addView(layout)
        }
        activity.setContentView(scroll)
        label(layout, title, 34f, true)
        label(layout, subtitle, 14f)
        return layout
    }
    fun label(parent: LinearLayout, value: String, size: Float = 17f, bold: Boolean = false) = TextView(activity).apply {
        text = value; textSize = size; setTextColor(if (size < 17) muted else this@CampusControls.text)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(8), 0, dp(12)); parent.addView(this)
    }
    fun card(parent: LinearLayout): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(12))
        background = GradientDrawable().apply { setColor(surface); cornerRadius = dp(22).toFloat() }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(8) })
    }
    fun check(parent: LinearLayout, title: String, checked: Boolean) = CheckBox(activity).apply {
        text = title; textSize = 16f; setTextColor(this@CampusControls.text); isChecked = checked; minHeight = dp(52)
        buttonTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, muted))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    fun action(parent: LinearLayout, title: String, primary: Boolean = true, click: (View) -> Unit) = Button(activity).apply {
        text = title; textSize = 16f; isAllCaps = false; minHeight = dp(52)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setTextColor(if (primary) Color.WHITE else accent)
        background = GradientDrawable().apply { setColor(if (primary) accent else surface); cornerRadius = dp(14).toFloat() }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        setOnClickListener(click)
    }
}
