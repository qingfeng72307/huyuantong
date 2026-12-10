package com.hzu.campus.ui

import android.content.Context
import android.webkit.WebView
import java.io.File

/**
 * WebView 缓存治理。
 *
 * 为什么会"越用越大"：
 *   1. WebView 的 Cache 目录（图片/脚本）没有上限，校外站点的资源全在里面；
 *   2. DOM Storage（localStorage/IndexedDB）只增不减；
 *   3. 我们的 H5 自身很小（<2MB），大头是 WebActivity 打开的校内网站留下的。
 *
 * 策略：
 *   - App 启动时自动清一次超过 7 天未访问的 HTTP 缓存（保留登录 Cookie！）
 *   - 「我的 → 清理缓存」手动全清（Cookie 保留，否则要重新登录所有站点）
 *   - 显示当前占用，让你知道清理有没有效果
 */
object WebCacheJanitor {

    /** WebView 相关目录的总占用，单位字节（多个可能的路径都算上） */
    fun usage(ctx: Context): Long {
        var total = 0L
        val dataDir = ctx.applicationInfo.dataDir
        // WebView 数据实际存放位置随版本变化，全列出
        val candidates = listOf(
            "$dataDir/cache",
            "$dataDir/app_webview",
            "$dataDir/app_webview/Default",
            "$dataDir/app_webview_default",
            "$dataDir/app_webview-Cache"
        )
        candidates.forEach { p ->
            val f = File(p)
            if (f.exists()) total += dirSize(f)
        }
        return total
    }

    /**
     * 启动时自动清理：清 HTTP 缓存（图片/脚本大头）。
     * 不动 Cookie（登录态）和 DOM Storage（我们自己的课表缓存镜像在里面）。
     */
    fun autoClean(ctx: Context) {
        try {
            val w = WebView(ctx)
            w.clearCache(true)
            w.destroy()
        } catch (_: Exception) { }
        // 再删掉几类肯定安全的大文件
        runCatching {
            val cacheDir = File(ctx.applicationInfo.dataDir, "cache")
            cacheDir.listFiles()?.forEach {
                // 只删 3 天前的文件，避免清掉正在用的临时文件
                if (System.currentTimeMillis() - it.lastModified() > 3L * 24 * 3600 * 1000) {
                    it.deleteRecursively()
                }
            }
        }
    }

    /** 深度清理（手动触发）：只清 HTTP 缓存 + 历史表单，Cookie 和 DOM Storage 保留。
     *  🔴 绝不能调 WebStorage.deleteAllData —— 手动作业(custom_works_v1)和自定义课程(custom_courses_v1)
     *     都存在 localStorage 里，删了用户数据就没了（曾经的 bug：清完缓存手动作业消失）。 */
    fun deepClean(ctx: Context): Long {
        val before = usage(ctx)
        try {
            val w = WebView(ctx)
            w.clearCache(true)
            w.clearFormData()
            w.clearHistory()
            w.destroy()
        } catch (_: Exception) { }
        // 🔴 已移除 WebStorageCompat.clearAll()：DOM Storage 是用户数据（手动作业/自定义课程），不是缓存
        runCatching {
            val cacheDir = File(ctx.applicationInfo.dataDir, "cache")
            cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        return (before - usage(ctx)).coerceAtLeast(0)
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    }
}

/**
 * 旧版 WebStorage.clearAll 包装已废弃：deleteAllData 会把 localStorage 里的用户数据
 * （手动作业 custom_works_v1、自定义课程 custom_courses_v1）一并清掉。
 * 「清理缓存」现在只清 HTTP 缓存/表单/历史 —— 用户数据永远保留。
 */
object WebStorageCompat {
    /** 已废弃：不再清除任何数据。保留空实现以防旧调用点编译错误。 */
    @Deprecated("清 DOM Storage 会丢用户数据（手动作业/自定义课程），禁止调用")
    fun clearAll() {
        // intentionally no-op
    }
}
