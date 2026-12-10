package com.hzu.campus.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.hzu.campus.R
import com.hzu.campus.net.Bridge
import com.hzu.campus.net.UiBridge

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var pendingExit = false
    private var pageReady = false
    private var pendingNavigation: Intent? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppAppearance.updateSystemBars(this)
        web.setBackgroundColor(getColor(R.color.campus_bg))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply { setBackgroundColor(getColor(R.color.campus_bg)) }
        setContentView(web)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
            // file:// 页面 fetch/XHR 任意 https 源（检查更新 JS 兜底用；仅本 App 私有页面，风险可控）
            @SuppressLint("SetJavaScriptEnabled")
            allowUniversalAccessFromFileURLs = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (url == "file:///android_asset/web/index.html") {
                    pageReady = true
                    pendingNavigation?.let { handleNewIntent(it) }
                }
            }
        }

        // 🔴 必须：WebView 默认不实现 confirm()/alert()
        web.webChromeClient = object : WebChromeClient() {
            override fun onJsConfirm(
                view: WebView, url: String?, message: String?, result: android.webkit.JsResult
            ): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message ?: "")
                    .setPositiveButton("确定") { _, _ -> result.confirm() }
                    .setNegativeButton("取消") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsAlert(
                view: WebView, url: String?, message: String?, result: android.webkit.JsResult
            ): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message ?: "")
                    .setPositiveButton("好的") { _, _ -> result.confirm() }
                    .show()
                return true
            }

            // 🔴 <input type=file> 支持：手动作业加图片用（相册选图）
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                pendingFileCb?.onReceiveValue(null)   // 上一个未完成的回调先清掉
                pendingFileCb = filePathCallback
                val intent = fileChooserParams.createIntent().apply {
                    addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                try {
                    startActivityForResult(intent, 3002)
                } catch (e: android.content.ActivityNotFoundException) {
                    pendingFileCb = null
                    Toast.makeText(this@MainActivity, "没有可用的相册应用", Toast.LENGTH_SHORT).show()
                    return false
                }
                return true
            }
        }

        // 两个桥：数据（Bridge）+ 导航/本地能力（UiBridge）
        val bridge = Bridge(this, web)
        web.addJavascriptInterface(bridge, "Android")
        // 后台 autoSyncNow 静态桥接：成绩/考试跟随同步间隔刷新
        com.hzu.campus.net.Bridge.BridgeAccess.host = bridge
        web.addJavascriptInterface(UiBridge(this, web), "Native")
        // 返回键协调桥：JS 决定"退二级页"还是"退 App"
        web.addJavascriptInterface(object : Any() {
            @JavascriptInterface
            fun exitApp() {
                runOnUiThread {
                    // 🔴 提示只弹一次：pendingExit 已 true 时不再重复 Toast
                    if (pendingExit) {
                        finishAffinity()
                    } else {
                        pendingExit = true
                        Toast.makeText(this@MainActivity,
                            "再按一次退出", Toast.LENGTH_SHORT).show()
                        web.postDelayed({ pendingExit = false }, 1600)
                    }
                }
            }
        }, "Back")

        web.loadUrl("file:///android_asset/web/index.html")

        handleNewIntent(intent)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { handleBack() }
        })

    }

    override fun onResume() {
        super.onResume()
        kotlin.concurrent.thread(name = "reminder-resume") {
            runCatching { ReminderScheduler.dataChanged(applicationContext) }
        }
        if (::web.isInitialized) web.evaluateJavascript("window.__serviceReturned && window.__serviceReturned()", null)
        if (::web.isInitialized) web.evaluateJavascript("window.__reminderResume && window.__reminderResume()", null)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2001) {
            kotlin.concurrent.thread { runCatching { ReminderScheduler.dataChanged(applicationContext) } }
            web.evaluateJavascript("window.__reminderResume && window.__reminderResume()", null)
        }
    }

    /**
     * 返回键：WebView 有历史先回退；
     * 否则问 JS 是否在二级页 —— 是则回一级页，否则退 App。
     */
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        WebLoginLauncher.onResult(this, requestCode, resultCode)
        // 图片选择结果：转 base64 回传 JS（手动作业备注图片）
        if (requestCode == 3002) {
            val cb = pendingFileCb
            pendingFileCb = null
            if (cb != null) {
                val uris = if (resultCode == RESULT_OK && data?.data != null) {
                    arrayOf(data.data!!)
                } else null
                if (uris != null) {
                    try {
                        val bytes = contentResolver.openInputStream(uris[0])?.use { it.readBytes() }
                        if (bytes != null && bytes.size <= 3 * 1024 * 1024) {
                            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                            web.evaluateJavascript(
                                "window.__imgPicked && window.__imgPicked('data:image/jpeg;base64,$b64')", null
                            )
                        } else {
                            Toast.makeText(this, "图片太大（限 3MB）", Toast.LENGTH_SHORT).show()
                            cb.onReceiveValue(null)
                        }
                    } catch (e: Exception) {
                        Toast.makeText(this, "读取图片失败", Toast.LENGTH_SHORT).show()
                        cb.onReceiveValue(null)
                    }
                } else {
                    cb.onReceiveValue(null)
                }
            }
        }
    }

    private var pendingFileCb: android.webkit.ValueCallback<Array<android.net.Uri>>? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNewIntent(intent)
    }

    private fun handleNewIntent(i: Intent?) {
        pendingNavigation = i
        if (!pageReady || i == null) return
        val card = i.getStringExtra("card")?.takeIf { it in listOf("wallet", "utilities", "course") }
        val page = i.getStringExtra("page")?.takeIf { it in listOf("schedule", "services", "study", "me", "workbench") }
        if (card != null) web.evaluateJavascript("window.__openCard && window.__openCard(${org.json.JSONObject.quote(card)})", null)
        else if (page != null) web.evaluateJavascript("window.__setTab && window.__setTab(${org.json.JSONObject.quote(page)})", null)
        pendingNavigation = null
    }

    private fun handleBack() {
        if (::web.isInitialized && web.canGoBack()) {
            web.goBack()
            return
        }
        web.evaluateJavascript("window.__back && window.__back()", null)
    }
}
