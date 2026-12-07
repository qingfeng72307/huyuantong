package com.hzu.campus.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import androidx.core.view.WindowCompat
import com.hzu.campus.R

/** App-owned preference; system widgets keep their independent per-widget theme. */
object AppAppearance {
    fun mode(context: Context): String = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .getString("mode", "system") ?: "system"

    fun save(context: Context, mode: String) {
        require(mode in listOf("system", "light", "dark")) { "未知外观模式" }
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("mode", mode).apply()
    }

    fun systemDark(context: Context): Boolean = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun dark(context: Context): Boolean = mode(context).let { it == "dark" || it == "system" && systemDark(context) }

    // MainActivity and WebActivity retain their WebViews across uiMode changes.
    fun updateSystemBars(activity: Activity) {
        val light = activity.resources.getBoolean(R.bool.campus_light_bars)
        activity.window.statusBarColor = activity.getColor(R.color.campus_bg)
        activity.window.navigationBarColor = activity.getColor(R.color.campus_navigation_bar)
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    fun apply(activity: Activity) {
        val dark = dark(activity)
        activity.window.statusBarColor = Color.parseColor(if (dark) "#000000" else "#F2F2F7")
        activity.window.navigationBarColor = Color.parseColor(if (dark) "#1C1C1E" else "#FFFFFF")
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
